package com.vyra.feature.chat

import com.vyra.core.data.ChatMessage
import com.vyra.core.data.MessageKind
import com.vyra.core.data.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

private val START = Instant.parse("2026-12-16T10:00:00Z")

private fun at(minutes: Long, from: String, kind: MessageKind = MessageKind.TEXT) = ChatMessage(
    key = "$from$minutes", id = "$from$minutes", chatId = "c1", sender = User(from, from, "", null, false),
    isOwn = from == "me", kind = kind, text = "Hi", attachment = null, post = null, story = null, quoted = null,
    reactions = emptyMap(), myReaction = null, isUnsent = false, createdAt = START + Duration.ofMinutes(minutes),
)

class GroupingTest {
    /** Oldest first here for reading; the chat holds them newest first. */
    private fun places(vararg oldestFirst: ChatMessage, hasMore: Boolean = false): List<Placement> {
        val messages = oldestFirst.reversed()
        return messages.indices.map { placement(messages, it, hasMore, ZoneOffset.UTC) }.reversed()
    }

    @Test fun `messages close together from one person join up, and a new sender starts a group`() {
        val p = places(at(0, "ben"), at(1, "ben"), at(2, "ben"), at(3, "me"))
        assertEquals(Placement(showTime = true, joinsOlder = false, joinsNewer = true), p[0])
        assertEquals(Placement(showTime = false, joinsOlder = true, joinsNewer = true), p[1])
        assertEquals(Placement(showTime = false, joinsOlder = true, joinsNewer = false), p[2])
        assertEquals(Placement(showTime = false, joinsOlder = false, joinsNewer = false), p[3])
    }

    @Test fun `five quiet minutes split a group, an hour shows the time`() {
        val p = places(at(0, "ben"), at(6, "ben"), at(70, "ben"))
        assertFalse(p[0].joinsNewer)
        assertFalse(p[1].showTime)
        assertFalse(p[1].joinsOlder)
        assertTrue(p[2].showTime)
    }

    @Test fun `a new day shows the time even after a short gap`() {
        val p = places(at(13 * 60 + 58, "ben"), at(14 * 60 + 1, "ben"))
        assertTrue(p[1].showTime)
        assertFalse(p[1].joinsOlder)
        assertFalse(p[0].joinsNewer)
    }

    @Test fun `no time over the oldest loaded message while older ones are still to come`() {
        assertFalse(places(at(0, "ben"), hasMore = true)[0].showTime)
        assertTrue(places(at(0, "ben"))[0].showTime)
    }

    @Test fun `notices never join a group`() {
        val p = places(at(0, "ben"), at(1, "ben", MessageKind.SYSTEM), at(2, "ben"))
        assertFalse(p[0].joinsNewer)
        assertFalse(p[2].joinsOlder)
    }

    @Test fun `up to three emoji are shown large, anything else in a bubble`() {
        listOf("❤️", " 😂😂 ", "👍🏽", "👨‍👩‍👧", "🇰🇪🔥✨").forEach { assertTrue(it, isJustEmoji(it)) }
        listOf("", "  ", "ok 👍", "😂😂😂😂", "123", ":)", "#").forEach { assertFalse(it, isJustEmoji(it)) }
    }

    @Test fun `times on the list are short`() {
        fun ago(minutes: Long) = shortAgo(START, START + Duration.ofMinutes(minutes))
        assertEquals(Ago.NOW to 0L, ago(0))
        assertEquals(Ago.MINUTES to 59L, ago(59))
        assertEquals(Ago.HOURS to 23L, ago(23 * 60 + 59))
        assertEquals(Ago.DAYS to 2L, ago(2 * 24 * 60))
        assertEquals(Ago.WEEKS to 3L, ago(3 * 7 * 24 * 60))
        // A phone clock behind the server's still says "now".
        assertEquals(Ago.NOW to 0L, shortAgo(START, START - Duration.ofMinutes(3)))
    }
}
