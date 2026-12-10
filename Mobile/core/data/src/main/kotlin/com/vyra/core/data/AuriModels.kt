package com.vyra.core.data

import com.vyra.core.network.AuriActionDto
import com.vyra.core.network.AuriMessageDto
import com.vyra.core.network.AuriSessionDto
import com.vyra.core.network.AuriStatusDto
import java.time.Instant

data class AuriStatus(
    /** False when the server has no AI. */
    val isAvailable: Boolean,
    /** Off in this person's settings, or too young. */
    val isEnabled: Boolean,
    val isAgeRestricted: Boolean,
    /** Scripted replies for development, not a real AI. */
    val isDemo: Boolean,
    val requestsLeft: Int,
    val requestsLimit: Int,
    val resetsAt: Instant,
)

internal fun AuriStatusDto.toStatus() = AuriStatus(
    isAvailable = available,
    isEnabled = enabledForYou,
    isAgeRestricted = ageRestricted,
    isDemo = provider == "fake",
    requestsLeft = (usage.requestsLimit - usage.requestsUsed).coerceAtLeast(0),
    requestsLimit = usage.requestsLimit,
    resetsAt = instant(usage.resetsAt),
)

/** What AURI is told about someone, and what it never sees. */
data class AuriContext(val context: String, val neverUsed: List<String>)

data class AuriSettings(val isEnabled: Boolean, val saveHistory: Boolean, val personalization: Boolean)

data class AuriSession(val id: String, val title: String, val lastMessageAt: Instant?)

internal fun AuriSessionDto.toSession() =
    AuriSession(id, title, lastMessageAt?.let(::instant) ?: instant(createdAt))

enum class AuriReplyStatus(val api: String) {
    COMPLETE("complete"),
    STREAMING("streaming"),
    STOPPED("stopped"),
    /** Cut off at the length limit. */
    TRUNCATED("truncated"),
    REFUSED("refused"),
    FAILED("failed"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api } ?: COMPLETE
    }
}

enum class AuriFeedback(val api: String) {
    NONE(""),
    UP("up"),
    DOWN("down"),
    /** Goes to VYRA's moderators. */
    REPORT("report"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api } ?: NONE
    }
}

data class AuriMessage(
    val id: String,
    val isOwn: Boolean,
    val text: String,
    val status: AuriReplyStatus,
    val feedback: AuriFeedback,
    val drafts: List<AuriDraft>,
    val createdAt: Instant,
)

internal fun AuriMessageDto.toMessage() = AuriMessage(
    id = id,
    isOwn = role == "user",
    text = content,
    status = AuriReplyStatus.of(status),
    feedback = AuriFeedback.of(feedback),
    drafts = actions.map { it.toDraft() },
    createdAt = instant(createdAt),
)

/** [field] is the text that can be changed before confirming, if any. */
enum class AuriDraftKind(val api: String, val field: String?) {
    CREATE_POST("create_post", "caption"),
    SEND_MESSAGE("send_message", "body"),
    FOLLOW_USER("follow_user", null),
    JOIN_MISSION("join_mission", null),
    JOIN_COMMUNITY("join_community", null),
    RESPOND_OPPORTUNITY("respond_opportunity", "message"),
    SHARE_POST("share_post", "body"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api }
    }
}

enum class AuriDraftStatus(val api: String) {
    PROPOSED("proposed"),
    CONFIRMED("confirmed"),
    CANCELLED("cancelled"),
    EXPIRED("expired"),
    FAILED("failed"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api } ?: EXPIRED
    }
}

/**
 * Something AURI prepared. Nothing happens until its owner confirms it, and then it's done with
 * their own permissions, exactly as if they had tapped the button themselves.
 */
data class AuriDraft(
    val id: String,
    /** `null` for kinds added to the server after this version of the app: [label] says what it is. */
    val kind: AuriDraftKind?,
    val label: String,
    /** The caption or message, which can be changed first. Empty for drafts without text. */
    val text: String,
    /** Who it's for or about, if anyone. */
    val username: String,
    /** The mission, community or listing it's about, as its owner named it. */
    val subject: String,
    val visibility: String,
    val status: AuriDraftStatus,
    /** Why it couldn't be done. */
    val error: String,
    /** What to open once it's done. */
    val opens: Destination?,
    val expiresAt: Instant,
) {
    val canEdit get() = kind?.field != null && status == AuriDraftStatus.PROPOSED
}

internal fun AuriActionDto.toDraft(): AuriDraft {
    val kind = AuriDraftKind.of(kind)
    fun payload(key: String) = payload[key] as? String ?: ""
    fun result(key: String) = (result[key] as? String)?.takeIf(String::isNotEmpty)
    val opens = when (kind) {
        AuriDraftKind.CREATE_POST -> result("post_id")?.let(Destination::Post)
        AuriDraftKind.SEND_MESSAGE, AuriDraftKind.SHARE_POST -> result("conversation_id")?.let(Destination::Chat)
        AuriDraftKind.FOLLOW_USER -> result("username")?.let(Destination::Person)
        AuriDraftKind.JOIN_MISSION -> result("enrollment_id")?.let(Destination::Mission)
        AuriDraftKind.JOIN_COMMUNITY -> result("slug")?.let(Destination::Community)
        AuriDraftKind.RESPOND_OPPORTUNITY -> result("opportunity_id")?.let(Destination::Opportunity)
        else -> null
    }
    return AuriDraft(
        id = id,
        kind = kind,
        label = kindLabel,
        text = kind?.field?.let(::payload).orEmpty(),
        username = payload("username"),
        subject = payload("title").ifEmpty { payload("name") },
        visibility = payload("visibility"),
        status = AuriDraftStatus.of(status),
        error = error,
        opens = opens,
        expiresAt = instant(expiresAt),
    )
}
