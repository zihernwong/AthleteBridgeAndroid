package com.athletebridge.android.data.model

import java.util.Date

data class ChatMessage(
    val id: String = "",
    val senderId: String = "",
    val text: String = "",
    val imageURL: String? = null,
    val timestamp: Date? = null,
    val isRead: Boolean = false,
    val readBy: Map<String, Date>? = null
)

data class ChatItem(
    val id: String = "",
    val participantIds: List<String> = emptyList(),
    val participantNames: Map<String, String> = emptyMap(),
    val lastMessage: String? = null,
    val lastMessageTime: Date? = null,
    val lastSenderId: String? = null,
    val unreadCount: Int = 0
)

/**
 * The other person in a one-to-one chat, read from the chat id: both apps name a chat by its two participants'
 * uids, sorted and joined with "_". Null if [chatId] isn't in that form or doesn't include [myUid].
 */
fun otherParticipantFromChatId(chatId: String, myUid: String?): String? {
    if (myUid.isNullOrBlank()) return null
    val parts = chatId.split('_')
    if (parts.size != 2 || myUid !in parts) return null
    return parts.firstOrNull { it != myUid }?.takeIf { it.isNotBlank() }
}
