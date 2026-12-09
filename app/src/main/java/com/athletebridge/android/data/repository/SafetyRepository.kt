package com.athletebridge.android.data.repository

import android.util.Log
import com.athletebridge.android.BuildConfig
import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SafetyRepository"

/**
 * Reporting and blocking, for Google Play's user-generated content policy.
 *
 *  - `reports/{autoId}`: one document per report, for the team to review in the Firebase console. It copies the
 *    reported text so it can still be judged after the author edits or deletes it.
 *  - `userBlocks/{uid}.blockedUserIds`: the people `uid` has blocked. The app hides their chats, messages,
 *    reviews, announcements, listings and profile from `uid`, and neither of them can message the other.
 *
 * Both collections are new and live in the database shared with the iOS app, which doesn't read them yet.
 */
@Singleton
class SafetyRepository @Inject constructor(
    private val firestore: FirebaseFirestore
) {
    /** The last block list seen for each user, for code that can't wait on a listener (incoming pushes). */
    private val lastKnownBlocks = ConcurrentHashMap<String, Set<String>>()

    /** Live set of the people [uid] has blocked. Emits immediately (empty when they've blocked no one). */
    fun observeBlockedUserIds(uid: String): Flow<Set<String>> {
        if (uid.isBlank()) return flowOf(emptySet())
        return callbackFlow {
            val registration = blocksDoc(uid).addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Fail open: a block list that can't be read must not hide every chat and profile
                    Log.w(TAG, "observeBlockedUserIds failed uid=$uid", error)
                    trySend(lastKnownBlocks[uid].orEmpty())
                    return@addSnapshotListener
                }
                val ids = blockedIdsIn(snapshot?.data)
                lastKnownBlocks[uid] = ids
                trySend(ids)
            }
            awaitClose { registration.remove() }
        }.distinctUntilChanged()
    }

    /** Live: whether [otherUid] has blocked [uid]. False when it can't be read. */
    fun observeIsBlockedBy(otherUid: String, uid: String): Flow<Boolean> {
        if (otherUid.isBlank() || uid.isBlank()) return flowOf(false)
        return callbackFlow {
            val registration = blocksDoc(otherUid).addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "observeIsBlockedBy failed other=$otherUid", error)
                    trySend(false)
                    return@addSnapshotListener
                }
                trySend(uid in blockedIdsIn(snapshot?.data))
            }
            awaitClose { registration.remove() }
        }.distinctUntilChanged()
    }

    /** The block list last loaded for [uid]; empty if it hasn't been loaded in this process. */
    fun lastKnownBlockedUserIds(uid: String): Set<String> = lastKnownBlocks[uid].orEmpty()

    suspend fun blockUser(uid: String, blockedUid: String): Result<Unit> {
        return try {
            require(uid.isNotBlank() && blockedUid.isNotBlank()) { "Missing user" }
            require(uid != blockedUid) { "You can't block yourself" }
            blocksDoc(uid).set(
                mapOf(
                    "blockedUserIds" to FieldValue.arrayUnion(blockedUid),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            lastKnownBlocks[uid] = lastKnownBlocks[uid].orEmpty() + blockedUid
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "blockUser failed", e)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(uid: String, blockedUid: String): Result<Unit> {
        return try {
            require(uid.isNotBlank() && blockedUid.isNotBlank()) { "Missing user" }
            blocksDoc(uid).set(
                mapOf(
                    "blockedUserIds" to FieldValue.arrayRemove(blockedUid),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            lastKnownBlocks[uid] = lastKnownBlocks[uid].orEmpty() - blockedUid
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "unblockUser failed", e)
            Result.failure(e)
        }
    }

    /** Files a report for the team to review. [details] is the reporter's optional explanation. */
    suspend fun submitReport(
        reporterId: String,
        target: ReportTarget,
        reason: ReportReason,
        details: String = ""
    ): Result<Unit> {
        return try {
            require(reporterId.isNotBlank()) { "Sign in to report" }
            val data = buildMap<String, Any> {
                put("reporterId", reporterId)
                put("reportedUserId", target.reportedUserId)
                put("reportedUserName", target.reportedUserName)
                put("contentType", target.type.code)
                put("contentPath", target.contentPath)
                put("contentId", target.contentPath.substringAfterLast('/'))
                put("contentText", target.contentText.take(MAX_CONTENT_CHARS))
                target.contentImageURL?.takeIf { it.isNotBlank() }?.let { put("contentImageURL", it) }
                put("reason", reason.code)
                put("details", details.trim().take(MAX_DETAILS_CHARS))
                put("status", "open")
                put("platform", "android")
                put("appVersion", BuildConfig.VERSION_NAME)
                put("createdAt", FieldValue.serverTimestamp())
            }
            firestore.collection("reports").add(data).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "submitReport failed", e)
            Result.failure(e)
        }
    }

    private fun blocksDoc(uid: String): DocumentReference = firestore.collection(BLOCKS).document(uid)

    companion object {
        const val BLOCKS = "userBlocks"
        const val MAX_CONTENT_CHARS = 2000
        const val MAX_DETAILS_CHARS = 1000

        internal fun blockedIdsIn(data: Map<String, Any?>?): Set<String> =
            (data?.get("blockedUserIds") as? List<*>).orEmpty()
                .filterIsInstance<String>()
                .filter { it.isNotBlank() }
                .toSet()
    }
}
