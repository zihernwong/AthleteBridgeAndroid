package com.athletebridge.android.data.repository

import android.os.Build
import android.util.Log
import com.athletebridge.android.BuildConfig
import com.athletebridge.android.data.model.FeedbackSubmission
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "FeedbackRepository"

/**
 * Feedback sent from Profile > Send Feedback, mostly by closed-test testers.
 *
 * `feedback/{autoId}`: one document per message, for the team to read in the Firebase console. Besides the
 * message it records who sent it, the app version and the phone, so a problem can be reproduced and its fix
 * traced to a release. `status` starts as "new"; the team can change it by hand as they work through them.
 *
 * The collection is new and lives in the database shared with the iOS app, which doesn't use it yet.
 */
@Singleton
class FeedbackRepository @Inject constructor(
    private val firestore: FirebaseFirestore
) {
    enum class Delivery {
        /** The server has it. */
        SENT,

        /** Saved on the phone but not yet confirmed (offline or a slow connection). Firestore sends it later. */
        QUEUED
    }

    /**
     * Saves [feedback]. Waits up to [confirmWithinMs] for the server, because Firestore holds a write made offline
     * until the phone reconnects. Past that it reports [Delivery.QUEUED] rather than leaving the sender waiting.
     */
    suspend fun submit(
        feedback: FeedbackSubmission,
        device: String = describeDevice(),
        confirmWithinMs: Long = CONFIRM_WITHIN_MS
    ): Result<Delivery> {
        return try {
            require(feedback.userId.isNotBlank()) { "Sign in to send feedback" }
            val message = feedback.message.trim()
            require(message.isNotEmpty()) { "Feedback is empty" }
            val data = buildMap<String, Any> {
                put("userId", feedback.userId)
                feedback.userType?.takeIf { it.isNotBlank() }?.let { put("userType", it) }
                feedback.userName?.takeIf { it.isNotBlank() }?.let { put("userName", it) }
                feedback.userEmail?.takeIf { it.isNotBlank() }?.let { put("userEmail", it) }
                feedback.category?.let { put("category", it.code) }
                put("message", message.take(MAX_MESSAGE_CHARS))
                put("status", "new")
                put("platform", "android")
                put("appVersion", BuildConfig.VERSION_NAME)
                put("appBuild", BuildConfig.VERSION_CODE)
                put("device", device)
                put("createdAt", FieldValue.serverTimestamp())
            }
            val write = firestore.collection(COLLECTION).add(data)
            val confirmed = withTimeoutOrNull(confirmWithinMs) { write.await() } != null
            Result.success(if (confirmed) Delivery.SENT else Delivery.QUEUED)
        } catch (e: Exception) {
            Log.e(TAG, "submit failed", e)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION = "feedback"
        const val MAX_MESSAGE_CHARS = 4000
        const val CONFIRM_WITHIN_MS = 10_000L

        /** Like "Google Pixel 8 · Android 15 (API 35)", so a problem can be tried on the same kind of phone. */
        fun describeDevice(
            manufacturer: String? = Build.MANUFACTURER,
            model: String? = Build.MODEL,
            release: String? = Build.VERSION.RELEASE,
            sdk: Int = Build.VERSION.SDK_INT
        ): String {
            val maker = manufacturer?.trim().orEmpty().replaceFirstChar { it.titlecase(Locale.US) }
            val name = model?.trim().orEmpty()
            val phone = when {
                name.isEmpty() -> maker
                maker.isEmpty() || name.startsWith(maker, ignoreCase = true) -> name
                else -> "$maker $name"
            }.ifEmpty { "Unknown phone" }
            val android = buildString {
                append("Android")
                release?.trim()?.takeIf { it.isNotEmpty() }?.let { append(' ').append(it) }
                if (sdk > 0) append(" (API ").append(sdk).append(')')
            }
            return "$phone · $android"
        }
    }
}
