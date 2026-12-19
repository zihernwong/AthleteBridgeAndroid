package com.athletebridge.android.ui.places

import com.athletebridge.android.data.model.SignupEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ShareEventTextTest {

    private val date = Calendar.getInstance(TimeZone.getDefault()).apply { set(2026, Calendar.DECEMBER, 20, 19, 0, 0) }.time

    private fun event(max: Int = 8, count: Int = 5, fee: Double? = 10.0) = SignupEvent(
        id = "abc123", placeName = "Bayview Badminton Club", title = "Sunday Doubles",
        eventDate = date, maxSignups = max, signupCount = count, feeUSD = fee
    )

    @Test
    fun `share text has the details and the public sign-up link`() {
        assertEquals(
            "Sunday Doubles · Sun, Dec 20 at 7:00 PM\nBayview Badminton Club\n$10.00 per player\n3 of 8 spots left\n" +
                "Sign up: https://athletesbridge.com/signup/?event=abc123",
            shareEventText(event())
        )
    }

    @Test
    fun `a full event points people to the waitlist and skips a missing fee`() {
        val text = shareEventText(event(count = 8, fee = null))
        assertTrue(text.contains("Full — join the waitlist in the app"))
        assertTrue(!text.contains("per player"))
    }

    @Test
    fun `facebook post text leaves the link to Facebook's preview card`() {
        assertEquals(
            "Sunday Doubles · Sun, Dec 20 at 7:00 PM\nBayview Badminton Club\n$10.00 per player\n3 of 8 spots left",
            facebookPostText(event())
        )
    }

    @Test
    fun `facebook share dialog gets the encoded sign-up link`() {
        assertEquals(
            "https://www.facebook.com/sharer/sharer.php?u=https%3A%2F%2Fathletesbridge.com%2Fsignup%2F%3Fevent%3Dabc123",
            facebookShareUrl(event())
        )
    }
}
