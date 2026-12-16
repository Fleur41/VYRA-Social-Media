package com.vyra.feature.notifications

import com.vyra.core.data.AppNotification
import com.vyra.core.data.NotificationKind
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The headings the list is split under, newest first. */
internal enum class Section { NEW, TODAY, THIS_WEEK, THIS_MONTH, EARLIER }

internal fun sectionOf(notification: AppNotification, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Section {
    if (!notification.isRead) return Section.NEW
    val time = notification.createdAt
    return when {
        time.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate() -> Section.TODAY
        Duration.between(time, now) < Duration.ofDays(7) -> Section.THIS_WEEK
        Duration.between(time, now) < Duration.ofDays(30) -> Section.THIS_MONTH
        else -> Section.EARLIER
    }
}

/** Kinds where several people doing the same to one thing read as one row: "amina and 3 others liked your post". */
private val GROUPED = setOf(NotificationKind.LIKE, NotificationKind.COMMENT_LIKE, NotificationKind.REPOST)

/** Whether [later], just below [earlier] in the list, folds into [earlier]'s row. */
internal fun foldsInto(earlier: AppNotification, later: AppNotification, now: Instant, zone: ZoneId = ZoneId.systemDefault()) =
    earlier.kind in GROUPED && later.kind == earlier.kind &&
        earlier.postId != null && later.postId == earlier.postId && later.commentId == earlier.commentId &&
        earlier.actor != null && later.actor != null &&
        sectionOf(earlier, now, zone) == sectionOf(later, now, zone)

/**
 * The rows of a loaded list: each notification's id with the ones shown in its row, itself first.
 * Those folded into an earlier row of their section, even one further up, get an empty list.
 */
internal fun fold(list: List<AppNotification>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): Map<String, List<AppNotification>> {
    val rows = LinkedHashMap<String, List<AppNotification>>()
    val leaders = mutableListOf<MutableList<AppNotification>>()
    for (notification in list) {
        val group = leaders.firstOrNull { foldsInto(it.first(), notification, now, zone) }
        if (group != null) {
            group += notification
            rows[notification.id] = emptyList()
        } else {
            val own = mutableListOf(notification)
            if (notification.kind in GROUPED) leaders += own
            rows[notification.id] = own
        }
    }
    return rows
}
