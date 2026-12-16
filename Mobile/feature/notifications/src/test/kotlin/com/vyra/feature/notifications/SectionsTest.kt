package com.vyra.feature.notifications

import com.vyra.core.data.AppNotification
import com.vyra.core.data.NotificationKind
import com.vyra.core.data.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private val NOW = Instant.parse("2026-12-16T15:00:00Z")

private fun note(
    hoursAgo: Long,
    kind: NotificationKind = NotificationKind.LIKE,
    by: String = "amina",
    post: String? = "p1",
    comment: String? = null,
    read: Boolean = true,
) = AppNotification(
    id = "$by$hoursAgo", kind = kind, fallback = "", actor = User(by, by, by, null, false), community = "", mission = "",
    destination = null, isRead = read, createdAt = NOW - Duration.ofHours(hoursAgo), postId = post, commentId = comment,
)

class SectionsTest {
    private fun section(n: AppNotification) = sectionOf(n, NOW, ZoneOffset.UTC)

    @Test fun `unread ones are new, the rest go by when`() {
        assertEquals(Section.NEW, section(note(400, read = false)))
        assertEquals(Section.TODAY, section(note(14)))
        assertEquals(Section.THIS_WEEK, section(note(16)))
        assertEquals(Section.THIS_WEEK, section(note(24 * 7 - 1)))
        assertEquals(Section.THIS_MONTH, section(note(24 * 7)))
        assertEquals(Section.EARLIER, section(note(24 * 30)))
    }

    private fun folds(a: AppNotification, b: AppNotification) = foldsInto(a, b, NOW, ZoneOffset.UTC)

    @Test fun `likes on one post from one section fold into one row`() {
        assertTrue(folds(note(1), note(2, by = "ben")))
        assertTrue(folds(note(1, NotificationKind.REPOST), note(2, NotificationKind.REPOST, by = "ben")))
    }

    @Test fun `different posts, kinds, comments or sections stay apart`() {
        assertFalse(folds(note(1), note(2, by = "ben", post = "p2")))
        assertFalse(folds(note(1), note(2, NotificationKind.COMMENT, by = "ben")))
        assertFalse(folds(note(1, NotificationKind.COMMENT, by = "a"), note(2, NotificationKind.COMMENT, by = "b")))
        assertFalse(
            folds(note(1, NotificationKind.COMMENT_LIKE, comment = "c1"), note(2, NotificationKind.COMMENT_LIKE, by = "b", comment = "c2")),
        )
        assertFalse(folds(note(1, read = false), note(2, by = "ben")))
        assertFalse(folds(note(1, post = null), note(2, by = "ben", post = null)))
    }

    @Test fun `likes on one post gather in the first row of their section, past other notifications`() {
        val first = note(1)
        val follow = note(2, NotificationKind.FOLLOW, by = "ben", post = null)
        val second = note(3, by = "ben")
        val elsewhere = note(4, by = "cleo", post = "p2")
        val third = note(5, by = "cleo")
        val rows = fold(listOf(first, follow, second, elsewhere, third), NOW, ZoneOffset.UTC)
        assertEquals(listOf(first, second, third), rows[first.id])
        assertEquals(listOf(follow), rows[follow.id])
        assertEquals(emptyList<AppNotification>(), rows[second.id])
        assertEquals(listOf(elsewhere), rows[elsewhere.id])
        assertEquals(emptyList<AppNotification>(), rows[third.id])
    }
}
