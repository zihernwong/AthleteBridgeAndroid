package com.athletebridge.android.ui.safety

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.SafetyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Report and block actions shared by every screen that shows other people's content, plus the signed-in
 * user's block list so those screens can hide blocked people. Pair it with [SafetyDialogs].
 */
@HiltViewModel
class SafetyViewModel @Inject constructor(
    private val safetyRepository: SafetyRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    val currentUserId: String get() = authRepository.currentUser?.uid.orEmpty()

    /** People the signed-in user has blocked. */
    val blockedUserIds: StateFlow<Set<String>> = currentUserId.let { uid ->
        safetyRepository.observeBlockedUserIds(uid)
            .stateIn(viewModelScope, SharingStarted.Eagerly, safetyRepository.lastKnownBlockedUserIds(uid))
    }

    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One short confirmation or error per action, for the screen to show. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    fun report(target: ReportTarget, reason: ReportReason, details: String, alsoBlock: Boolean) {
        val uid = currentUserId
        val name = target.reportedUserName.ifBlank { "this user" }
        viewModelScope.launch {
            if (safetyRepository.submitReport(uid, target, reason, details).isFailure) {
                _messages.send("Couldn't send your report. Check your connection and try again.")
                return@launch
            }
            if (alsoBlock && target.reportedUserId.isNotBlank()) {
                val blocked = safetyRepository.blockUser(uid, target.reportedUserId).isSuccess
                _messages.send(
                    if (blocked) "Report sent and $name blocked."
                    else "Report sent, but $name couldn't be blocked. Try again."
                )
            } else {
                _messages.send("Thanks for your report. We'll review it.")
            }
        }
    }

    fun block(userId: String, name: String) {
        val label = name.ifBlank { "User" }
        viewModelScope.launch {
            val result = safetyRepository.blockUser(currentUserId, userId)
            _messages.send(if (result.isSuccess) "$label blocked." else "Couldn't block $label. Try again.")
        }
    }

    fun unblock(userId: String, name: String) {
        val label = name.ifBlank { "User" }
        viewModelScope.launch {
            val result = safetyRepository.unblockUser(currentUserId, userId)
            _messages.send(if (result.isSuccess) "$label unblocked." else "Couldn't unblock $label. Try again.")
        }
    }
}
