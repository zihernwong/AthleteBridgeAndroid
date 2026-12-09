package com.athletebridge.android.ui.safety

import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.model.ReportedContentType
import com.athletebridge.android.data.repository.AuthRepository
import com.athletebridge.android.data.repository.SafetyRepository
import com.athletebridge.android.testutil.FakeFirestore
import com.athletebridge.android.testutil.MainDispatcherRule
import com.athletebridge.android.testutil.fakeUser
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SafetyViewModelTest {

    @get:Rule val main = MainDispatcherRule()

    private val fake = FakeFirestore()
    private val repo = SafetyRepository(fake.instance)

    private fun viewModel(uid: String? = "amy") = SafetyViewModel(
        repo,
        mockk<AuthRepository> { every { currentUser } returns uid?.let { fakeUser(it) } }
    )

    private val message = ReportTarget(
        type = ReportedContentType.CHAT_MESSAGE,
        reportedUserId = "zed",
        reportedUserName = "Zed",
        contentPath = "chats/amy_zed/messages/m1",
        contentText = "you'll regret it"
    )

    private fun blockedBy(uid: String) = fake.doc("userBlocks/$uid")?.get("blockedUserIds")

    @Test
    fun `the block list is the signed-in user's`() {
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("zed")))
        fake.seed("userBlocks/bob", mapOf("blockedUserIds" to listOf("cat")))
        assertEquals(setOf("zed"), viewModel().blockedUserIds.value)
        assertEquals("amy", viewModel().currentUserId)
    }

    @Test
    fun `reporting files the report and thanks the user`() = runBlocking {
        val vm = viewModel()
        vm.report(message, ReportReason.VIOLENCE, "", alsoBlock = false)
        assertEquals("Thanks for your report. We'll review it.", vm.messages.first())
        assertEquals("violence", fake.docsIn("reports").values.single()["reason"])
        assertNull(blockedBy("amy"))
    }

    @Test
    fun `reporting can block the person too`() = runBlocking {
        val vm = viewModel()
        vm.report(message, ReportReason.HARASSMENT, "threats", alsoBlock = true)
        assertEquals("Report sent and Zed blocked.", vm.messages.first())
        assertEquals(1, fake.docsIn("reports").size)
        assertEquals(listOf("zed"), blockedBy("amy"))
    }

    @Test
    fun `a report that can't be sent says so and blocks no one`() = runBlocking {
        val vm = viewModel(uid = null)
        vm.report(message, ReportReason.SPAM, "", alsoBlock = true)
        assertEquals("Couldn't send your report. Check your connection and try again.", vm.messages.first())
        assertTrue(fake.docsIn("reports").isEmpty())
        assertTrue(fake.docsIn("userBlocks").isEmpty())
    }

    @Test
    fun `block and unblock confirm by name`() = runBlocking {
        val vm = viewModel()
        vm.block("zed", "Zed")
        assertEquals("Zed blocked.", vm.messages.first())
        assertEquals(listOf("zed"), blockedBy("amy"))
        vm.unblock("zed", "Zed")
        assertEquals("Zed unblocked.", vm.messages.first())
        assertEquals(emptyList<String>(), blockedBy("amy"))
    }

    @Test
    fun `blocking yourself fails visibly`() = runBlocking {
        val vm = viewModel()
        vm.block("amy", "Amy")
        assertEquals("Couldn't block Amy. Try again.", vm.messages.first())
        assertNull(blockedBy("amy"))
    }
}
