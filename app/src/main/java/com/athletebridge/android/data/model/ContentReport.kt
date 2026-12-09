package com.athletebridge.android.data.model

/** Why someone reported a user or something they posted. [code] is what's stored in reports/{id}.reason. */
enum class ReportReason(val code: String, val label: String) {
    SPAM("spam", "Spam or scam"),
    HARASSMENT("harassment", "Harassment or bullying"),
    HATE("hate", "Hate speech or symbols"),
    SEXUAL("sexual", "Nudity or sexual content"),
    VIOLENCE("violence", "Violence or threats"),
    IMPERSONATION("impersonation", "Pretending to be someone else"),
    OTHER("other", "Something else")
}

/** What a report is about. [code] is stored in reports/{id}.contentType; [noun] is how the app names it. */
enum class ReportedContentType(val code: String, val noun: String) {
    USER("user", "user"),
    CHAT_MESSAGE("chat_message", "message"),
    REVIEW("review", "review"),
    ANNOUNCEMENT("announcement", "announcement"),
    PLAYER_LISTING("player_listing", "listing")
}

/**
 * The person or post being reported. [contentPath] is the Firestore document the report is about (for a person
 * reported from a chat, the chat). [contentText] and [contentImageURL] copy what the reporter saw, so the report
 * still shows it if the author edits or deletes it.
 */
data class ReportTarget(
    val type: ReportedContentType,
    val reportedUserId: String,
    val reportedUserName: String = "",
    val contentPath: String = "",
    val contentText: String = "",
    val contentImageURL: String? = null
)
