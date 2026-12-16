package com.vyra.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val START = Instant.parse("2026-12-16T10:00:00Z")

class ShortAgoTest {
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
