package com.athletebridge.android.ui.theme

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.model.ThemePreference
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.ThemePreferenceRepository
import com.athletebridge.android.data.repository.ThemePreferenceStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The light/dark choice from Profile > Appearance. A change shows at once (it's kept on the phone first)
 * and is then saved to the user's profile in Firestore; signing in loads the choice saved there.
 */
@HiltViewModel
class ThemeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val repository: ThemePreferenceRepository,
    private val store: ThemePreferenceStore
) : ViewModel() {

    /** Null until this phone's copy has been read, so the app doesn't flash the wrong theme at launch. */
    val preference: StateFlow<ThemePreference?> =
        store.preference.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Bumped on every change the user makes, so a slower read from Firestore doesn't undo it. */
    private var localChanges = 0

    /** Loads each signed-in user's saved choice. Called once, by the activity. */
    fun syncWithAccount() {
        viewModelScope.launch {
            authRepository.observeAuthState()
                .map { it?.uid }
                .distinctUntilChanged()
                .collect { uid ->
                    if (uid == null) return@collect
                    val changesBefore = localChanges
                    repository.fetch(uid).onSuccess { saved ->
                        // A profile with no choice saved means "follow the phone", even if the
                        // previous account on this phone had picked one.
                        if (localChanges == changesBefore) store.set(saved ?: ThemePreference.SYSTEM)
                    }
                }
        }
    }

    fun setPreference(preference: ThemePreference, isCoach: Boolean) {
        localChanges++
        viewModelScope.launch {
            store.set(preference)
            val uid = authRepository.currentUser?.uid ?: return@launch
            // Offline, Firestore keeps the write and sends it later; the phone's copy is already set.
            repository.save(uid, isCoach, preference)
        }
    }
}
