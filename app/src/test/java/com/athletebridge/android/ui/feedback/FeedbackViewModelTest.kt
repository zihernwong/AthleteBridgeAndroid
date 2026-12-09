package com.athletebridge.android.ui.feedback

import com.athletebridge.android.data.model.FeedbackCategory
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.FeedbackRepository
import com.athletebridge.android.data.repository.FeedbackRepository.Delivery
import com.athletebridge.android.testutil.FakeFirestore
import com.athletebridge.android.testutil.MainDispatcherRule
import com.athletebridge.android.testutil.fakeUser
import com.google.firebase.auth.FirebaseUser
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FeedbackViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val fake = FakeFirestore()

    private fun auth(user: FirebaseUser?, type: String? = "Client") = mockk<AuthRepository> {
        every { currentUser } returns user
        coEvery { fetchUserType(any()) } returns type
    }

    private val amy = fakeUser("amy", name = "Amy Lee", email = "amy@example.com")

    private fun viewModel(
        user: FirebaseUser? = amy,
        repository: FeedbackRepository = FeedbackRepository(fake.instance)
    ) = FeedbackViewModel(repository, auth(user))

    private fun sent() = fake.docsIn("feedback").values.single()

    @Test
    fun `sending saves the feedback with who sent it, then says thanks`() {
        val vm = viewModel()
        vm.selectCategory(FeedbackCategory.IDEA)
        vm.updateMessage("Let me filter coaches by price")
        vm.send()

        assertEquals("amy", sent()["userId"])
        assertEquals("Client", sent()["userType"])
        assertEquals("Amy Lee", sent()["userName"])
        assertEquals("amy@example.com", sent()["userEmail"])
        assertEquals("idea", sent()["category"])
        assertEquals("Let me filter coaches by price", sent()["message"])
        assertEquals(Delivery.SENT, vm.uiState.value.delivery)
        assertFalse(vm.uiState.value.isSending)
        // It can't be sent twice by tapping again
        assertFalse(vm.uiState.value.canSend)
        vm.send()
        assertEquals(1, fake.docsIn("feedback").size)
    }

    @Test
    fun `a blank message can't be sent`() {
        val vm = viewModel()
        vm.updateMessage("  \n ")
        assertFalse(vm.uiState.value.canSend)
        vm.send()
        assertTrue(fake.docsIn("feedback").isEmpty())
        assertNull(vm.uiState.value.delivery)
    }

    @Test
    fun `tapping the chosen category again clears it`() {
        val vm = viewModel()
        vm.selectCategory(FeedbackCategory.PROBLEM)
        vm.selectCategory(FeedbackCategory.OTHER)
        assertEquals(FeedbackCategory.OTHER, vm.uiState.value.category)
        vm.selectCategory(FeedbackCategory.OTHER)
        assertNull(vm.uiState.value.category)

        vm.updateMessage("No category")
        vm.send()
        assertFalse(sent().containsKey("category"))
    }

    @Test
    fun `signed out, it asks to sign in again and sends nothing`() {
        val vm = viewModel(user = null)
        vm.updateMessage("The app crashes when I open Bookings")
        vm.send()
        assertEquals("Sign in again to send feedback.", vm.uiState.value.error)
        assertTrue(fake.docsIn("feedback").isEmpty())
    }

    @Test
    fun `a failed send keeps the message so it can be sent again`() {
        val failing = mockk<FeedbackRepository> {
            coEvery { submit(any(), any(), any()) } returns Result.failure(IllegalStateException("offline"))
        }
        val vm = viewModel(repository = failing)
        vm.updateMessage("Chat is slow")
        vm.send()

        assertEquals("Couldn't send your feedback. Check your connection and try again.", vm.uiState.value.error)
        assertEquals("Chat is slow", vm.uiState.value.message)
        assertNull(vm.uiState.value.delivery)
        assertTrue(vm.uiState.value.canSend)
        // Typing again clears the error
        vm.updateMessage("Chat is slow to load")
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `feedback saved offline is reported as queued`() {
        val queued = mockk<FeedbackRepository> {
            coEvery { submit(any(), any(), any()) } returns Result.success(Delivery.QUEUED)
        }
        val vm = viewModel(repository = queued)
        vm.updateMessage("Sent from the subway")
        vm.send()
        assertEquals(Delivery.QUEUED, vm.uiState.value.delivery)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun `starting over clears the form for more feedback`() {
        val vm = viewModel()
        vm.selectCategory(FeedbackCategory.PROBLEM)
        vm.updateMessage("First thing")
        vm.send()
        vm.startOver()

        assertEquals(FeedbackUiState(), vm.uiState.value)
        vm.updateMessage("Second thing")
        vm.send()
        assertEquals(2, fake.docsIn("feedback").size)
    }

    @Test
    fun `the message is capped as it's typed`() {
        val vm = viewModel()
        vm.updateMessage("x".repeat(FeedbackRepository.MAX_MESSAGE_CHARS + 50))
        assertEquals(FeedbackRepository.MAX_MESSAGE_CHARS, vm.uiState.value.message.length)
    }
}
