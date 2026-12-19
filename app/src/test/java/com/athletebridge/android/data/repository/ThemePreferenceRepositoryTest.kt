package com.athletebridge.android.data.repository

import com.athletebridge.android.data.model.ThemePreference
import com.athletebridge.android.testutil.FakeFirestore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePreferenceRepositoryTest {

    private val fake = FakeFirestore()
    private val repo = ThemePreferenceRepository(fake.instance)

    @Test
    fun `a coach's choice is saved on their coach profile and read back`() = runBlocking {
        fake.seed("coaches/mei", mapOf("FirstName" to "Mei"))

        assertTrue(repo.save("mei", isCoach = true, preference = ThemePreference.DARK).isSuccess)

        assertEquals("dark", fake.doc("coaches/mei")?.get("ThemePreference"))
        assertEquals("Mei", fake.doc("coaches/mei")?.get("FirstName"))
        assertEquals(ThemePreference.DARK, repo.fetch("mei").getOrThrow())
    }

    @Test
    fun `a client's choice is saved on their client profile and read back`() = runBlocking {
        fake.seed("clients/alex", mapOf("name" to "Alex Kim"))

        assertTrue(repo.save("alex", isCoach = false, preference = ThemePreference.LIGHT).isSuccess)

        assertEquals("light", fake.doc("clients/alex")?.get("ThemePreference"))
        assertNull(fake.doc("coaches/alex"))
        assertEquals(ThemePreference.LIGHT, repo.fetch("alex").getOrThrow())
    }

    @Test
    fun `a profile with no choice saved reads as no preference`() = runBlocking {
        fake.seed("clients/sam", mapOf("name" to "Sam Lee"))

        assertNull(repo.fetch("sam").getOrThrow())
    }

    @Test
    fun `someone with no profile yet gets a failure, so the phone keeps its own choice`() = runBlocking {
        assertTrue(repo.fetch("nobody").isFailure)
    }

    @Test
    fun `stored codes are read loosely and unknown ones ignored`() {
        assertEquals(ThemePreference.DARK, ThemePreference.fromCode(" Dark "))
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromCode("system"))
        assertNull(ThemePreference.fromCode("sepia"))
        assertNull(ThemePreference.fromCode(null))
    }
}
