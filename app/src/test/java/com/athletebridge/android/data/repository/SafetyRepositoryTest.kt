package com.athletebridge.android.data.repository

import com.athletebridge.android.BuildConfig
import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.model.ReportedContentType
import com.athletebridge.android.testutil.FakeFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyRepositoryTest {

    private val fake = FakeFirestore()
    private val repo = SafetyRepository(fake.instance)

    @Test
    fun `blocking adds to the blocker's list once, and unblocking removes it`() = runBlocking {
        repo.blockUser("amy", "zed").getOrThrow()
        repo.blockUser("amy", "zed").getOrThrow()
        repo.blockUser("amy", "bob").getOrThrow()
        assertEquals(listOf("zed", "bob"), fake.doc("userBlocks/amy")!!["blockedUserIds"])
        assertEquals(fake.serverTime, fake.doc("userBlocks/amy")!!["updatedAt"])
        assertEquals(setOf("zed", "bob"), repo.observeBlockedUserIds("amy").first())

        repo.unblockUser("amy", "zed").getOrThrow()
        assertEquals(listOf("bob"), fake.doc("userBlocks/amy")!!["blockedUserIds"])
        assertEquals(setOf("bob"), repo.observeBlockedUserIds("amy").first())
        // Blocking is one-way: zed's own list is untouched
        assertNull(fake.doc("userBlocks/zed"))
    }

    @Test
    fun `blocking keeps the rest of the document`() = runBlocking {
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("bob"), "note" to "kept"))
        repo.blockUser("amy", "zed").getOrThrow()
        assertEquals(listOf("bob", "zed"), fake.doc("userBlocks/amy")!!["blockedUserIds"])
        assertEquals("kept", fake.doc("userBlocks/amy")!!["note"])
    }

    @Test
    fun `you can't block yourself or a missing user`() = runBlocking {
        assertTrue(repo.blockUser("amy", "amy").isFailure)
        assertTrue(repo.blockUser("amy", "").isFailure)
        assertTrue(repo.blockUser("", "zed").isFailure)
        assertNull(fake.doc("userBlocks/amy"))
    }

    @Test
    fun `no block list means nobody is blocked`() = runBlocking {
        assertEquals(emptySet<String>(), repo.observeBlockedUserIds("amy").first())
        assertEquals(emptySet<String>(), repo.observeBlockedUserIds("").first())
        assertFalse(repo.observeIsBlockedBy("zed", "amy").first())
    }

    @Test
    fun `a malformed block list is read as far as it makes sense`() = runBlocking {
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("zed", "", 42, null)))
        assertEquals(setOf("zed"), repo.observeBlockedUserIds("amy").first())
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to "zed"))
        assertEquals(emptySet<String>(), repo.observeBlockedUserIds("amy").first())
    }

    @Test
    fun `whether someone blocked you is read from their list`() = runBlocking {
        fake.seed("userBlocks/zed", mapOf("blockedUserIds" to listOf("amy")))
        assertTrue(repo.observeIsBlockedBy("zed", "amy").first())
        assertFalse(repo.observeIsBlockedBy("amy", "zed").first())
    }

    @Test
    fun `the last block list seen is remembered for incoming pushes`() = runBlocking {
        assertEquals(emptySet<String>(), repo.lastKnownBlockedUserIds("amy"))
        fake.seed("userBlocks/amy", mapOf("blockedUserIds" to listOf("zed")))
        repo.observeBlockedUserIds("amy").first()
        assertEquals(setOf("zed"), repo.lastKnownBlockedUserIds("amy"))
        repo.blockUser("amy", "bob").getOrThrow()
        assertEquals(setOf("zed", "bob"), repo.lastKnownBlockedUserIds("amy"))
        repo.unblockUser("amy", "zed").getOrThrow()
        assertEquals(setOf("bob"), repo.lastKnownBlockedUserIds("amy"))
    }

    @Test
    fun `a report records who, what, why and a copy of the content`() = runBlocking {
        val target = ReportTarget(
            type = ReportedContentType.CHAT_MESSAGE,
            reportedUserId = "zed",
            reportedUserName = "Zed Park",
            contentPath = "chats/amy_zed/messages/m1",
            contentText = "buy followers at spam.example",
            contentImageURL = "https://example.com/p.jpg"
        )
        repo.submitReport("amy", target, ReportReason.SPAM, "  keeps sending this  ").getOrThrow()

        val report = fake.docsIn("reports").values.single()
        assertEquals("amy", report["reporterId"])
        assertEquals("zed", report["reportedUserId"])
        assertEquals("Zed Park", report["reportedUserName"])
        assertEquals("chat_message", report["contentType"])
        assertEquals("chats/amy_zed/messages/m1", report["contentPath"])
        assertEquals("m1", report["contentId"])
        assertEquals("buy followers at spam.example", report["contentText"])
        assertEquals("https://example.com/p.jpg", report["contentImageURL"])
        assertEquals("spam", report["reason"])
        assertEquals("keeps sending this", report["details"])
        assertEquals("open", report["status"])
        assertEquals("android", report["platform"])
        assertEquals(BuildConfig.VERSION_NAME, report["appVersion"])
        assertEquals(fake.serverTime, report["createdAt"])
    }

    @Test
    fun `report text is capped and a missing image is left out`() = runBlocking {
        val target = ReportTarget(ReportedContentType.REVIEW, "zed", contentPath = "reviews/r1", contentText = "x".repeat(5000))
        repo.submitReport("amy", target, ReportReason.OTHER, "y".repeat(5000)).getOrThrow()
        val report = fake.docsIn("reports").values.single()
        assertEquals(SafetyRepository.MAX_CONTENT_CHARS, (report["contentText"] as String).length)
        assertEquals(SafetyRepository.MAX_DETAILS_CHARS, (report["details"] as String).length)
        assertFalse(report.containsKey("contentImageURL"))
    }

    @Test
    fun `reporting needs a signed-in reporter`() = runBlocking {
        val target = ReportTarget(ReportedContentType.USER, "zed", contentPath = "coaches/zed")
        assertTrue(repo.submitReport("", target, ReportReason.HARASSMENT).isFailure)
        assertTrue(fake.docsIn("reports").isEmpty())
    }
}
