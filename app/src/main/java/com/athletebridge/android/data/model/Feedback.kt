package com.athletebridge.android.data.model

/** What a piece of feedback is about. [code] is what's stored in feedback/{id}.category. */
enum class FeedbackCategory(val code: String, val label: String) {
    PROBLEM("problem", "Problem"),
    IDEA("idea", "Idea"),
    OTHER("other", "Other")
}

/**
 * Feedback as someone wrote it in Profile > Send Feedback, with who sent it. [userType], [userName] and
 * [userEmail] are whatever is known about the sender, so the team can reply and see which side of the app
 * (coach or client) it's about.
 */
data class FeedbackSubmission(
    val userId: String,
    val message: String,
    val category: FeedbackCategory? = null,
    val userType: String? = null,
    val userName: String? = null,
    val userEmail: String? = null
)
