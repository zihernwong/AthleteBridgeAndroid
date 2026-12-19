package com.athletebridge.android.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class SignupOpeningAndHistoryTest {

    private val event = Date(1_800_000_000_000L)

    @Test
    fun `sign-ups open hours before the event, or at an exact time, or right away`() {
        val e = SignupEvent(eventDate = event, opensHoursBefore = 48)
        assertEquals(Date(event.time - 48 * 3_600_000L), e.signupOpensAt)
        assertFalse(e.isSignupOpen(Date(event.time - 49 * 3_600_000L)))
        assertTrue(e.isSignupOpen(Date(event.time - 47 * 3_600_000L)))

        val exact = Date(event.time - 5_000)
        assertEquals(exact, SignupEvent(eventDate = event, opensAt = exact, opensHoursBefore = 48).signupOpensAt)

        assertNull(SignupEvent(eventDate = event).signupOpensAt)
        assertTrue(SignupEvent(eventDate = event).isSignupOpen(Date(0)))
    }

    @Test
    fun `history wording matches the web admin`() {
        assertEquals("Jordan withdrew", SignupHistoryEntry(type = "withdrew", name = "Jordan").text)
        assertEquals("Jordan signed up on the web", SignupHistoryEntry(type = "signed_up", name = "Jordan").text)
        assertEquals("Priya signed up in the app", SignupHistoryEntry(type = "signed_up", name = "Priya", source = "app").text)
        assertEquals("Capacity changed from 6 to 8", SignupHistoryEntry(type = "capacity_changed", from = 6, to = 8).text)
        assertTrue(SignupHistoryEntry(type = "left").isWithdrawal)
        assertFalse(SignupHistoryEntry(type = "removed").isWithdrawal)
    }
}
