package com.athletebridge.android.data.repository

import com.athletebridge.android.BuildConfig
import com.athletebridge.android.data.model.FeedbackCategory
import com.athletebridge.android.data.model.FeedbackSubmission
import com.athletebridge.android.data.repository.FeedbackRepository.Delivery
import com.athletebridge.android.testutil.FakeFirestore
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackRepositoryTest {

    private val fake = FakeFirestore()
    private val repo = FeedbackRepository(fake.instance)

    private val amy = FeedbackSubmission(
        userId = "amy",
        message = "  The calendar skips Sunday  ",
        category = FeedbackCategory.PROBLEM,
        userType = "Client",
        userName = "Amy Lee",
        userEmail = "amy@example.com"
    )

    @Test
    fun `feedback records who sent it, what they said, and on which build and phone`() = runBlocking {
        assertEquals(Delivery.SENT, repo.submit(amy, device = "Google Pixel 8 · Android 15 (API 35)").getOrThrow())

        val doc = fake.docsIn("feedback").values.single()
        assertEquals("amy", doc["userId"])
        assertEquals("Client", doc["userType"])
        assertEquals("Amy Lee", doc["userName"])
        assertEquals("amy@example.com", doc["userEmail"])
        assertEquals("problem", doc["category"])
        assertEquals("The calendar skips Sunday", doc["message"])
        assertEquals("new", doc["status"])
        assertEquals("android", doc["platform"])
        assertEquals(BuildConfig.VERSION_NAME, doc["appVersion"])
        assertEquals(BuildConfig.VERSION_CODE, doc["appBuild"])
        assertEquals("Google Pixel 8 · Android 15 (API 35)", doc["device"])
        assertEquals(fake.serverTime, doc["createdAt"])
    }

    @Test
    fun `long feedback is capped and unknown details are left out`() = runBlocking {
        repo.submit(FeedbackSubmission("amy", "x".repeat(10_000), userName = " "), device = "phone").getOrThrow()

        val doc = fake.docsIn("feedback").values.single()
        assertEquals(FeedbackRepository.MAX_MESSAGE_CHARS, (doc["message"] as String).length)
        listOf("userType", "userName", "userEmail", "category").forEach { assertFalse(it, doc.containsKey(it)) }
    }

    @Test
    fun `feedback needs a signed-in sender and some text`() = runBlocking {
        assertTrue(repo.submit(FeedbackSubmission("", "hello"), device = "phone").isFailure)
        assertTrue(repo.submit(FeedbackSubmission("amy", "  \n "), device = "phone").isFailure)
        assertTrue(fake.docsIn("feedback").isEmpty())
    }

    @Test
    fun `feedback the server hasn't confirmed in time is queued, not lost`() = runTest {
        val unconfirmed = TaskCompletionSource<DocumentReference>().task
        val feedback = mockk<CollectionReference> { every { add(any()) } returns unconfirmed }
        val firestore = mockk<FirebaseFirestore> { every { collection("feedback") } returns feedback }

        val delivery = FeedbackRepository(firestore).submit(amy, device = "phone").getOrThrow()

        // Firestore keeps the write and sends it when the phone reconnects; the sender isn't left waiting
        assertEquals(Delivery.QUEUED, delivery)
        verify(exactly = 1) { feedback.add(any()) }
    }

    @Test
    fun `the phone is described by maker, model and Android version`() {
        assertEquals(
            "Google Pixel 8 · Android 15 (API 35)",
            FeedbackRepository.describeDevice("Google", "Pixel 8", "15", 35)
        )
        assertEquals(
            "Samsung SM-S918U · Android 14 (API 34)",
            FeedbackRepository.describeDevice("samsung", "SM-S918U", "14", 34)
        )
        // A model name that already starts with the maker isn't doubled
        assertEquals(
            "motorola edge 2024 · Android 14 (API 34)",
            FeedbackRepository.describeDevice("motorola", "motorola edge 2024", "14", 34)
        )
        assertEquals("Unknown phone · Android", FeedbackRepository.describeDevice(null, " ", null, 0))
    }

    @Test
    fun `the real phone can be described without failing`() {
        // On the JVM the Build fields are empty; on a phone they're filled in
        assertTrue(FeedbackRepository.describeDevice().contains("Android"))
    }
}
