package com.vyra.feature.chat

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import com.vyra.core.data.ChatMessage
import com.vyra.core.data.MessageKind
import java.text.BreakIterator
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Messages closer than this from the same person sit together as one group of bubbles. */
private val GROUP_GAP: Duration = Duration.ofMinutes(5)

/** A quiet spell this long gets the time shown above the next message. */
private val TIME_GAP: Duration = Duration.ofHours(1)

/**
 * Where a message sits in the conversation. The rounded corners where it touches its neighbours
 * are smaller, the sender's photo goes by the last one of a group, and a time goes above
 * a message that comes after a quiet spell.
 */
internal data class Placement(val showTime: Boolean, val joinsOlder: Boolean, val joinsNewer: Boolean)

/** [messages] newest first, as the chat holds them. */
internal fun placement(messages: List<ChatMessage>, index: Int, hasMore: Boolean, zone: ZoneId = ZoneId.systemDefault()): Placement {
    val message = messages[index]
    val older = messages.getOrNull(index + 1)
    val newer = messages.getOrNull(index - 1)
    val showTime = if (older == null) !hasMore else startsAfterQuiet(older, message, zone)
    return Placement(
        showTime = showTime,
        joinsOlder = older != null && !showTime && together(older, message),
        joinsNewer = newer != null && !startsAfterQuiet(message, newer, zone) && together(message, newer),
    )
}

private fun startsAfterQuiet(before: ChatMessage, after: ChatMessage, zone: ZoneId) =
    Duration.between(before.createdAt, after.createdAt) >= TIME_GAP ||
        before.createdAt.atZone(zone).toLocalDate() != after.createdAt.atZone(zone).toLocalDate()

private fun together(before: ChatMessage, after: ChatMessage) =
    before.kind != MessageKind.SYSTEM && after.kind != MessageKind.SYSTEM &&
        before.isOwn == after.isOwn && before.sender?.id == after.sender?.id &&
        Duration.between(before.createdAt, after.createdAt) < GROUP_GAP

/** Up to three emoji and nothing else: shown large, without a bubble. */
internal fun isJustEmoji(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isLetterOrDigit() }) return false
    var count = 0
    val characters = BreakIterator.getCharacterInstance().apply { setText(trimmed) }
    var start = characters.first()
    var end = characters.next()
    while (end != BreakIterator.DONE) {
        val cluster = trimmed.substring(start, end)
        if (cluster.isNotBlank()) {
            if (!cluster.codePoints().anyMatch(::isEmojiCodePoint) || ++count > 3) return false
        }
        start = end
        end = characters.next()
    }
    return count > 0
}

private fun isEmojiCodePoint(code: Int) =
    code in 0x1F000..0x1FAFF || code in 0x2600..0x27BF || code in 0x2300..0x23FF ||
        code in 0x2B00..0x2BFF || code == 0x00A9 || code == 0x00AE || code in 0x2190..0x21FF

/** How long ago, in the fewest letters, as on a chat list. */
internal enum class Ago { NOW, MINUTES, HOURS, DAYS, WEEKS }

internal fun shortAgo(time: Instant, now: Instant): Pair<Ago, Long> {
    val minutes = ChronoUnit.MINUTES.between(time, now).coerceAtLeast(0)
    return when {
        minutes < 1 -> Ago.NOW to 0
        minutes < 60 -> Ago.MINUTES to minutes
        minutes < 60 * 24 -> Ago.HOURS to minutes / 60
        minutes < 60 * 24 * 7 -> Ago.DAYS to minutes / (60 * 24)
        else -> Ago.WEEKS to minutes / (60 * 24 * 7)
    }
}

/** "now", "5m", "3h", "2d", "4w". */
@Composable
internal fun shortTime(time: Instant): String {
    val (unit, n) = shortAgo(time, Instant.now())
    return when (unit) {
        Ago.NOW -> stringResource(R.string.ago_now)
        Ago.MINUTES -> stringResource(R.string.ago_minutes, n)
        Ago.HOURS -> stringResource(R.string.ago_hours, n)
        Ago.DAYS -> stringResource(R.string.ago_days, n)
        Ago.WEEKS -> stringResource(R.string.ago_weeks, n)
    }
}

/** Above a message after a quiet spell: "2:22 PM" today, "Mon 6:12 PM" this week, else the date and time. */
@Composable
internal fun separatorTime(time: Instant): String {
    val context = LocalContext.current
    val locale = LocalLocale.current
    return remember(time, locale) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val sameDay = time.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
        val flags = DateUtils.FORMAT_SHOW_TIME or when {
            sameDay -> 0
            Duration.between(time, now) < Duration.ofDays(6) -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
            else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        }
        DateUtils.formatDateTime(context, time.toEpochMilli(), flags)
    }
}
