package com.athletebridge.android.ui.chat

import com.athletebridge.android.data.model.otherParticipantFromChatId
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.ChatRepository
import com.athletebridge.android.data.repository.ClientRepository
import com.athletebridge.android.data.repository.CoachRepository
import com.athletebridge.android.data.repository.SafetyRepository
import com.athletebridge.android.testutil.FakeFirestore
import com.athletebridge.android.testutil.MainDispatcherRule
import com.athletebridge.android.testutil.fakeUser
import com.google.firebase.Timestamp
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.Date

class ChatViewModelSafetyTest {

    @get:Rule val main = MainDispatcherRule()

    private val fake = FakeFirestore()

    private fun viewModel(uid: String = "amy") = ChatViewModel(
        chatRepository = ChatRepository(fake.instance, mockk(relaxed = true)),
        authRepository = mockk<AuthRepository> { every { currentUser } returns fakeUser(uid) },
        coachRepository = CoachRepository(fake.instance, mockk(relaxed = true)),
        clientRepository = ClientRepository(fake.instance, mockk(relaxed = true)),
        notificationRepository = mockk(relaxed = true),
        photoRepository = mockk(relaxed = true),
        safetyRepository = SafetyRepository(fake.instance),
        firestore = fake.instance
    )

    private fun seedChat(id: String, vararg participants: String, lastSender: String) = fake.seed(
        "chats/$id", mapOf(
            "participants" to participants.toList(),
            "lastMessageText" to "hello",
            "lastMessageAt" to Timestamp(Date(2_000_000)),
            "lastSenderId" to lastSender
        )
    )

    private fun seedMessages() {
        fake.seed("chats/amy_zed/messages/m1", mapOf("senderId" to "zed", "text" to "hi", "createdAt" to Timestamp(Date(1_000))))
        fake.seed("chats/amy_zed/messages/m2", mapOf("senderId" to "amy", "text" to "hey", "createdAt" to Timestamp(Date(2_000))))
    }

    private fun messageTexts() = fake.docsIn("chats/amy_zed/messages").values.map { it["text"] }

    @Test
    fun `chats with people you blocked are hidden, so they can't show as unread`() {
        seedChat("amy_zed", "amy", "zed", lastSender = "zed")
        seedChat("amy_bob", "amy", "bob", lastSender = "bob")
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("zed")))

        val vm = viewModel()
        vm.observeChats()

        val chats = vm.chatsState.value.chats
        assertEquals(listOf("amy_bob"), chats.map { it.id })
        assertEquals(1, chats.count { it.unreadCount > 0 })
    }

    @Test
    fun `blocking someone hides their messages and stops you sending`() {
        seedChat("amy_zed", "amy", "zed", lastSender = "zed")
        seedMessages()
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("zed")))

        val vm = viewModel()
        vm.observeChat("amy_zed")
        val state = vm.chatScreenState.value
        assertEquals("zed", state.otherUserId)
        assertEquals(listOf("hey"), state.messages.map { it.text })
        assertTrue(state.blockedByMe)
        assertFalse(state.canSend)

        vm.sendMessage("amy_zed", "are you there?")
        assertEquals(listOf("hi", "hey"), messageTexts())
    }

    @Test
    fun `when the other person blocked you, you can read the chat but not reply`() {
        seedChat("amy_zed", "amy", "zed", lastSender = "zed")
        seedMessages()
        fake.seed("userBlocks/zed", mapOf("blockedUserIds" to listOf("amy")))

        val vm = viewModel()
        vm.observeChat("amy_zed")
        val state = vm.chatScreenState.value
        assertEquals(listOf("hi", "hey"), state.messages.map { it.text })
        assertFalse(state.blockedByMe)
        assertTrue(state.blockedByOther)
        assertFalse(state.canSend)

        vm.sendMessage("amy_zed", "hello?")
        assertEquals(2, messageTexts().size)
    }

    @Test
    fun `the first message to someone creates the chat instead of being lost`() {
        // "Message" on a coach's profile opens chat/amy_zed before any chat document exists
        val vm = viewModel()
        vm.observeChat("amy_zed")
        assertEquals("zed", vm.chatScreenState.value.otherUserId)
        assertTrue(vm.chatScreenState.value.canSend)

        vm.sendMessage("amy_zed", "Hi coach, are you free Saturday?")

        assertEquals(listOf("Hi coach, are you free Saturday?"), messageTexts())
        val chat = fake.doc("chats/amy_zed")!!
        assertEquals(listOf("amy", "zed"), chat["participants"])
        assertEquals("Hi coach, are you free Saturday?", chat["lastMessageText"])
    }

    @Test
    fun `chats with older ids are never re-created under the two-uid id`() {
        fake.seed("chats/legacy1", mapOf("participants" to listOf("amy", "zed")))
        val vm = viewModel()
        vm.observeChat("legacy1")
        assertEquals("zed", vm.chatScreenState.value.otherUserId)

        vm.sendMessage("legacy1", "still works")

        assertEquals(listOf("still works"), fake.docsIn("chats/legacy1/messages").values.map { it["text"] })
        assertNull(fake.doc("chats/amy_zed"))
    }

    @Test
    fun `the other participant is read from a two-uid chat id`() {
        assertEquals("zed", otherParticipantFromChatId("amy_zed", "amy"))
        assertEquals("amy", otherParticipantFromChatId("amy_zed", "zed"))
        assertNull(otherParticipantFromChatId("amy_zed", "bob"))
        assertNull(otherParticipantFromChatId("amy_zed", null))
        assertNull(otherParticipantFromChatId("legacy1", "amy"))
        assertNull(otherParticipantFromChatId("a_b_c", "a"))
        assertNull(otherParticipantFromChatId("amy_amy", "amy"))
    }
}
