package com.athletebridge.android.ui.feedback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.model.FeedbackCategory
import com.athletebridge.android.data.model.FeedbackSubmission
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.FeedbackRepository
import com.athletebridge.android.data.repository.FeedbackRepository.Delivery
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FeedbackUiState(
    val category: FeedbackCategory? = null,
    val message: String = "",
    val isSending: Boolean = false,
    /** Set once the feedback has gone; the screen then thanks the sender. */
    val delivery: Delivery? = null,
    val error: String? = null
) {
    val canSend: Boolean get() = message.isNotBlank() && !isSending && delivery == null
}

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val feedbackRepository: FeedbackRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedbackUiState())
    val uiState: StateFlow<FeedbackUiState> = _uiState.asStateFlow()

    /** Coach or client, looked up while the sender writes. Left out of the feedback if it isn't known by then. */
    private var userType: String? = null

    init {
        authRepository.currentUser?.uid?.takeIf { it.isNotBlank() }?.let { uid ->
            viewModelScope.launch { userType = authRepository.fetchUserType(uid) }
        }
    }

    /** Picks [category], or clears it if it's already picked. */
    fun selectCategory(category: FeedbackCategory) {
        _uiState.update { it.copy(category = if (it.category == category) null else category) }
    }

    fun updateMessage(text: String) {
        _uiState.update { it.copy(message = text.take(FeedbackRepository.MAX_MESSAGE_CHARS), error = null) }
    }

    fun send() {
        val state = _uiState.value
        if (!state.canSend) return
        val user = authRepository.currentUser
        val uid = user?.uid?.takeIf { it.isNotBlank() }
        if (uid == null) {
            _uiState.update { it.copy(error = "Sign in again to send feedback.") }
            return
        }
        _uiState.update { it.copy(isSending = true, error = null) }
        viewModelScope.launch {
            val result = feedbackRepository.submit(
                FeedbackSubmission(
                    userId = uid,
                    message = state.message,
                    category = state.category,
                    userType = userType,
                    userName = user.displayName,
                    userEmail = user.email
                )
            )
            _uiState.update { current ->
                result.fold(
                    onSuccess = { current.copy(isSending = false, delivery = it) },
                    onFailure = {
                        current.copy(
                            isSending = false,
                            error = "Couldn't send your feedback. Check your connection and try again."
                        )
                    }
                )
            }
        }
    }

    /** Clears the form to write another piece of feedback. */
    fun startOver() {
        _uiState.value = FeedbackUiState()
    }
}
