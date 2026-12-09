package com.athletebridge.android.ui.safety

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.athletebridge.android.data.model.ReportReason
import com.athletebridge.android.data.model.ReportTarget
import com.athletebridge.android.data.model.ReportedContentType
import com.athletebridge.android.ui.theme.AthleteBridgeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The report and block controls render, and pass on what the user chose. Nothing here touches Firebase. */
@RunWith(AndroidJUnit4::class)
class SafetyComponentsTest {

    @get:Rule val compose = createComposeRule()

    private val message = ReportTarget(
        type = ReportedContentType.CHAT_MESSAGE,
        reportedUserId = "zed",
        reportedUserName = "Zed Park",
        contentPath = "chats/amy_zed/messages/m1",
        contentText = "you'll regret it"
    )

    @Test
    fun menuOffersReportAndBlock() {
        var reported = false
        var blocked = false
        compose.setContent {
            AthleteBridgeTheme {
                SafetyMenu(
                    reportLabel = "Report Zed Park",
                    onReport = { reported = true },
                    blockName = "Zed Park",
                    isBlocked = false,
                    onBlock = { blocked = true },
                    onUnblock = {}
                )
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Report Zed Park").assertIsDisplayed()
        compose.onNodeWithText("Block Zed Park").performClick()
        assertTrue(blocked)
        assertFalse(reported)

        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Report Zed Park").performClick()
        assertTrue(reported)
    }

    @Test
    fun menuOffersUnblockOnceBlocked() {
        var unblocked = false
        compose.setContent {
            AthleteBridgeTheme {
                SafetyMenu("Report profile", {}, "Zed Park", isBlocked = true, onBlock = {}, onUnblock = { unblocked = true })
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Block Zed Park").assertDoesNotExist()
        compose.onNodeWithText("Unblock Zed Park").performClick()
        assertTrue(unblocked)
    }

    @Test
    fun menuWithoutAKnownAuthorOnlyReports() {
        compose.setContent {
            AthleteBridgeTheme {
                SafetyMenu("Report announcement", {}, blockName = null, isBlocked = false, onBlock = {}, onUnblock = {})
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Report announcement").assertIsDisplayed()
        compose.onNodeWithText("Block", substring = true).assertDoesNotExist()
    }

    @Test
    fun reportNeedsAReasonAndCanBlockToo() {
        var sent: Triple<ReportReason, String, Boolean>? = null
        compose.setContent {
            AthleteBridgeTheme {
                ReportDialog(message, offerBlock = true, onDismiss = {}, onSubmit = { r, d, b -> sent = Triple(r, d, b) })
            }
        }
        compose.onNodeWithText("Report message").assertIsDisplayed()
        compose.onNodeWithText("Send Report").assertIsNotEnabled()

        compose.onNodeWithText("Harassment or bullying").performScrollTo().performClick()
        compose.onNodeWithText("Details (optional)").performScrollTo().performTextInput("Third time this week")
        compose.onNodeWithText("Also block Zed Park").performScrollTo().performClick()
        compose.onNodeWithText("Zed Park won't be told who reported them.", substring = true).assertExists()
        compose.onNodeWithText("Send Report").assertIsEnabled().performClick()

        assertEquals(Triple(ReportReason.HARASSMENT, "Third time this week", true), sent)
    }

    @Test
    fun reportWithoutTheBlockOption() {
        var sent: Triple<ReportReason, String, Boolean>? = null
        var dismissed = false
        compose.setContent {
            AthleteBridgeTheme {
                ReportDialog(message, offerBlock = false, onDismiss = { dismissed = true }, onSubmit = { r, d, b -> sent = Triple(r, d, b) })
            }
        }
        compose.onNodeWithText("Also block", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
        assertNull(sent)

        compose.onNodeWithText("Spam or scam").performScrollTo().performClick()
        compose.onNodeWithText("Send Report").performClick()
        assertEquals(Triple(ReportReason.SPAM, "", false), sent)
    }

    @Test
    fun blockAsksFirst() {
        var confirmed = false
        compose.setContent {
            AthleteBridgeTheme { BlockUserDialog(name = "Zed Park", onDismiss = {}, onConfirm = { confirmed = true }) }
        }
        compose.onNodeWithText("Block Zed Park?").assertIsDisplayed()
        compose.onNodeWithText("Profile > Blocked Users", substring = true).assertExists()
        compose.onNodeWithText("Block").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun blockedNoticeOffersUnblock() {
        var unblocked = false
        compose.setContent {
            AthleteBridgeTheme {
                BlockedNotice("You blocked Zed Park. You won't see their messages.", actionLabel = "Unblock", onAction = { unblocked = true })
            }
        }
        compose.onNodeWithText("You blocked Zed Park. You won't see their messages.").assertIsDisplayed()
        compose.onNodeWithText("Unblock").performClick()
        assertTrue(unblocked)
    }
}
