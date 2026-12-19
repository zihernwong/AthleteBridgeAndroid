package com.athletebridge.android.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.athletebridge.android.data.model.ThemePreference
import com.google.firebase.firestore.FirebaseFirestore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ThemePreference"

/**
 * The user's light/dark choice, kept in Firestore on their own profile document (coaches/{uid} or clients/{uid},
 * field [FIELD]) so it follows them to a new phone. Profile saves merge into those documents, so they leave
 * this field alone.
 */
@Singleton
class ThemePreferenceRepository @Inject constructor(
    private val firestore: FirebaseFirestore
) {
    /**
     * The preference stored for [uid]: success(null) if the user has a profile but never picked one,
     * failure if it couldn't be read or the user has no profile yet (so the caller keeps what it has).
     */
    suspend fun fetch(uid: String): Result<ThemePreference?> = try {
        val coach = firestore.collection("coaches").document(uid).get().await()
        val doc = if (coach.exists()) coach else firestore.collection("clients").document(uid).get().await()
        if (doc.exists()) Result.success(ThemePreference.fromCode(doc.getString(FIELD)))
        else Result.failure(NoSuchElementException("No profile for $uid yet"))
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read theme preference", e)
        Result.failure(e)
    }

    /** Stores [preference] on the profile of a coach ([isCoach]) or client. */
    suspend fun save(uid: String, isCoach: Boolean, preference: ThemePreference): Result<Unit> = try {
        firestore.collection(if (isCoach) "coaches" else "clients").document(uid)
            .update(FIELD, preference.code).await()
        Result.success(Unit)
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't save theme preference", e)
        Result.failure(e)
    }

    companion object {
        const val FIELD = "ThemePreference"
    }
}

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore(name = "theme")

/**
 * This phone's copy of the preference, so the app opens in the right theme before Firestore answers,
 * and keeps it offline.
 */
@Singleton
class ThemePreferenceStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val key = stringPreferencesKey("theme_preference")

    val preference: Flow<ThemePreference> = context.themeDataStore.data
        .map { ThemePreference.fromCode(it[key]) ?: ThemePreference.SYSTEM }
        .catch { e ->
            Log.w(TAG, "Couldn't read local theme preference", e)
            emit(ThemePreference.SYSTEM)
        }

    suspend fun set(preference: ThemePreference) {
        context.themeDataStore.edit { it[key] = preference.code }
    }
}
