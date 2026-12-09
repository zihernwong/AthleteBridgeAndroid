package com.athletebridge.android.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.athletebridge.android.data.model.ChatItem
import com.athletebridge.android.data.model.ChatMessage
import com.athletebridge.android.data.model.otherParticipantFromChatId
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.ChatRepository
import com.athletebridge.android.data.repository.CoachRepository
import com.athletebridge.android.data.repository.ClientRepository
import com.athletebridge.android.data.repository.NotificationRepository
import com.athletebridge.android.data.repository.SafetyRepository
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

private const val TAG = "ChatViewModel"

data class ChatsListUiState(
    val chats: List<ChatItem> = emptyList(),
    val isLoading: Boolean = true
)

data class ChatScreenUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isLoading: Boolean = true,
    val otherUserId: String = "",
    val otherUserName: String = "",
    val otherIsTyping: Boolean = false,
    val isSendingImage: Boolean = false,
    /** You blocked the other person: their messages are hidden and you can't send. */
    val blockedByMe: Boolean = false,
    /** The other person blocked you: you can't send. */
    val blockedByOther: Boolean = false
) {
    val canSend: Boolean get() = !blockedByMe && !blockedByOther
    val showTyping: Boolean get() = otherIsTyping && !blockedByMe
}

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository,
    private val coachRepository: CoachRepository,
    private val clientRepository: ClientRepository,
    private val notificationRepository: NotificationRepository,
    private val photoRepository: com.athletebridge.android.data.repository.PhotoRepository,
    private val safetyRepository: SafetyRepository,
    private val firestore: FirebaseFirestore
) : ViewModel() {

    val currentUid: String? get() = authRepository.currentUser?.uid

    private val _chatsState = MutableStateFlow(ChatsListUiState())
    val chatsState: StateFlow<ChatsListUiState> = _chatsState.asStateFlow()

    /** Number of conversations with unread messages. */
    val unreadCount: StateFlow<Int> = _chatsState
        .map { state -> state.chats.count { it.unreadCount > 0 } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _chatScreenState = MutableStateFlow(ChatScreenUiState())
    val chatScreenState: StateFlow<ChatScreenUiState> = _chatScreenState.asStateFlow()

    fun observeChats() {
        viewModelScope.launch {
            // Wait for auth to be ready rather than bailing out — uid may be null
            // briefly at startup even though the user is logged in.
            val uid = currentUid ?: run {
                Log.d(TAG, "observeChats: uid null, waiting for auth state...")
                authRepository.observeAuthState().filterNotNull().first().uid
            }
            Log.d(TAG, "observeChats: starting for uid=$uid")
            _chatsState.value = _chatsState.value.copy(isLoading = true)
            try {
                // Conversations with people you've blocked are hidden (and so never count as unread)
                chatRepository.observeChatsForUser(uid).combine(safetyRepository.observeBlockedUserIds(uid)) { chats, blocked ->
                    chats.filterNot { chat -> chat.participantIds.any { it != uid && it in blocked } }
                }.collect { chats ->
                    Log.d(TAG, "observeChats: received ${chats.size} chats")
                    val resolvedChats = chats.map { chat ->
                        val otherUid = chat.participantIds.firstOrNull { it != uid } ?: ""
                        val name = resolveUserNameCached(otherUid)
                        chat.copy(participantNames = mapOf(otherUid to name))
                    }
                    _chatsState.value = ChatsListUiState(chats = resolvedChats, isLoading = false)
                }
            } catch (e: Exception) {
                Log.e(TAG, "observeChats error", e)
                _chatsState.value = ChatsListUiState(isLoading = false)
            }
        }
    }

    fun observeChat(chatId: String) {
        Log.d(TAG, "observeChat called, chatId=$chatId, uid=$currentUid")
        val me = currentUid
        // Mark chat as read immediately when opened
        me?.let { uid ->
            viewModelScope.launch { chatRepository.markChatRead(chatId, uid) }
        }
        viewModelScope.launch {
            _chatScreenState.value = ChatScreenUiState(isLoading = true)

            // A chat opened from a profile has no document until its first message: its id still names both people
            val otherUid = otherParticipantFromChatDoc(chatId)
                ?: otherParticipantFromChatId(chatId, me)
                ?: ""
            try {
                val otherName = resolveUserNameCached(otherUid)
                _chatScreenState.update { it.copy(otherUserId = otherUid, otherUserName = otherName) }

                // Typing indicator for the other participant
                if (otherUid.isNotEmpty()) {
                    typingListenJob?.cancel()
                    typingListenJob = viewModelScope.launch {
                        chatRepository.observeTyping(chatId, otherUid).collect { typing ->
                            _chatScreenState.update { it.copy(otherIsTyping = typing) }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "observeChat: error resolving the other participant's name", e)
            }

            // Whether the other person has blocked us (we then can't send)
            if (me != null && otherUid.isNotEmpty()) {
                blockedByOtherJob?.cancel()
                blockedByOtherJob = viewModelScope.launch {
                    safetyRepository.observeIsBlockedBy(otherUid, me).collect { blocked ->
                        _chatScreenState.update { it.copy(blockedByOther = blocked) }
                    }
                }
            }

            Log.d(TAG, "observeChat: starting message collection for chatId=$chatId")
            val myBlocks = me?.let { safetyRepository.observeBlockedUserIds(it) } ?: flowOf(emptySet())
            try {
                // Messages from people we've blocked are hidden
                chatRepository.observeMessages(chatId).combine(myBlocks) { messages, blocked ->
                    messages to blocked
                }.collect { (messages, blocked) ->
                    Log.d(TAG, "observeChat: received ${messages.size} messages")
                    _chatScreenState.update {
                        it.copy(
                            messages = messages.filterNot { message -> message.senderId in blocked },
                            blockedByMe = otherUid.isNotEmpty() && otherUid in blocked,
                            isLoading = false
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "observeChat: collect threw exception", e)
                _chatScreenState.update { it.copy(isLoading = false) }
            }
            Log.d(TAG, "observeChat: coroutine ended for chatId=$chatId")
        }
    }

    /** The other participant listed on the chat document (cache first, then network), or null if there's none yet. */
    private suspend fun otherParticipantFromChatDoc(chatId: String): String? {
        return try {
            val chatDoc = try {
                firestore.collection("chats").document(chatId).get(Source.CACHE).await()
            } catch (cacheEx: Exception) {
                Log.d(TAG, "observeChat: chat doc not cached, fetching from network")
                firestore.collection("chats").document(chatId).get().await()
            }
            Log.d(TAG, "observeChat: chatDoc exists=${chatDoc.exists()}, fields=${chatDoc.data?.keys}")
            val data = chatDoc.data ?: emptyMap()

            val allUids = mutableSetOf<String>()
            @Suppress("UNCHECKED_CAST")
            (data["participants"] as? List<String>)?.let { allUids.addAll(it) }
            @Suppress("UNCHECKED_CAST")
            (data["participantRefs"] as? List<*>)?.forEach { ref ->
                (ref as? com.google.firebase.firestore.DocumentReference)?.id?.let { allUids.add(it) }
            }
            Log.d(TAG, "observeChat: allUids=$allUids, currentUid=$currentUid")
            allUids.firstOrNull { it != currentUid }
        } catch (e: Exception) {
            Log.e(TAG, "observeChat: error reading chat doc", e)
            null
        }
    }

    fun sendMessage(chatId: String, text: String) {
        val uid = currentUid ?: return
        val state = _chatScreenState.value
        if (!state.canSend) return
        stopTyping(chatId)
        viewModelScope.launch {
            ensureChatExists(chatId, uid, state.otherUserId)
            chatRepository.sendMessage(chatId, uid, text, "")
            // Notification is handled by the backend Cloud Function triggered on new messages,
            // matching iOS behavior (iOS ChatView does not write to pendingNotifications).
        }
    }

    fun sendImage(chatId: String, imageBytes: ByteArray) {
        val uid = currentUid ?: return
        val state = _chatScreenState.value
        if (!state.canSend) return
        viewModelScope.launch {
            _chatScreenState.update { it.copy(isSendingImage = true) }
            ensureChatExists(chatId, uid, state.otherUserId)
            val filename = "${System.currentTimeMillis()}.jpg"
            photoRepository.uploadChatImage(chatId, imageBytes, filename).onSuccess { url ->
                chatRepository.sendImageMessage(chatId, uid, url)
            }
            _chatScreenState.update { it.copy(isSendingImage = false) }
        }
    }

    private val chatsKnownToExist = mutableSetOf<String>()

    /**
     * Creates the chat document before the first message. "Message" on a coach, player or partner opens the chat
     * by id without creating it, and sending only updates the chat document, which fails (losing the message)
     * when it doesn't exist. Only ids in the shared two-uid format are created, so legacy chats are left alone.
     */
    private suspend fun ensureChatExists(chatId: String, uid: String, knownOtherUid: String) {
        // Sending before the chat finished loading: the id still names the other person
        val otherUid = knownOtherUid.ifEmpty { otherParticipantFromChatId(chatId, uid).orEmpty() }
        if (chatId in chatsKnownToExist || otherUid.isEmpty()) return
        if (otherParticipantFromChatId(chatId, uid) != otherUid) return
        try {
            chatRepository.createOrGetChat(uid, otherUid)
            chatsKnownToExist += chatId
        } catch (e: Exception) {
            Log.e(TAG, "ensureChatExists failed chatId=$chatId", e)
        }
    }

    // ── Typing state (mirrors iOS: write true on keystroke, auto-clear after a pause) ──

    private var typingListenJob: kotlinx.coroutines.Job? = null
    private var blockedByOtherJob: kotlinx.coroutines.Job? = null
    private var typingClearJob: kotlinx.coroutines.Job? = null
    private var iAmTyping = false

    fun onTyping(chatId: String) {
        val uid = currentUid ?: return
        if (!iAmTyping) {
            iAmTyping = true
            viewModelScope.launch { chatRepository.setTyping(chatId, uid, true) }
        }
        typingClearJob?.cancel()
        typingClearJob = viewModelScope.launch {
            kotlinx.coroutines.delay(3_000)
            iAmTyping = false
            chatRepository.setTyping(chatId, uid, false)
        }
    }

    fun stopTyping(chatId: String) {
        typingClearJob?.cancel()
        val uid = currentUid ?: return
        if (iAmTyping) {
            iAmTyping = false
            viewModelScope.launch { chatRepository.setTyping(chatId, uid, false) }
        }
    }

    suspend fun createOrGetChat(otherUid: String): String {
        val uid = currentUid ?: return ""
        return chatRepository.createOrGetChat(uid, otherUid)
    }

    private suspend fun resolveUserName(uid: String): String {
        // Try coach first, then client (network fetch — use only where hanging is acceptable)
        val coach = coachRepository.fetchCoach(uid)
        if (coach != null && coach.name.isNotBlank()) return coach.name
        val client = clientRepository.fetchClient(uid)
        if (client != null && client.name.isNotBlank()) return client.name
        return "User"
    }

    // Try cache first; fall back to network on cache miss
    private suspend fun resolveUserNameCached(uid: String): String {
        if (uid.isBlank()) return "User"
        val coach = coachRepository.fetchCoach(uid, Source.CACHE)
            ?: coachRepository.fetchCoach(uid)
        if (coach != null && coach.name.isNotBlank()) return coach.name
        val client = clientRepository.fetchClient(uid, Source.CACHE)
            ?: clientRepository.fetchClient(uid)
        if (client != null && client.name.isNotBlank()) return client.name
        return "User"
    }
}
