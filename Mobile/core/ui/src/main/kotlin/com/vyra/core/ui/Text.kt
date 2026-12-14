package com.vyra.core.ui

import android.icu.text.CompactDecimalFormat
import android.text.format.DateUtils
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import java.time.Instant

private val MENTION = Regex("""@([A-Za-z0-9._]+)""")

/** Where the server's [mentions] are in [text]. Other @words stay plain, because nobody is behind them. */
internal fun mentionRanges(text: String, mentions: List<String>): List<Pair<IntRange, String>> {
    val known = mentions.associateBy { it.lowercase() }
    return MENTION.findAll(text).mapNotNull { match ->
        // "@amina." at the end of a sentence means amina.
        val name = match.groupValues[1].trimEnd('.')
        known[name.lowercase()]?.let { (match.range.first..match.range.first + name.length) to it }
    }.toList()
}

/** Text written by people, with mentions that open a profile. */
@Composable
fun UserText(
    text: String,
    mentions: List<String>,
    onUser: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    val color = MaterialTheme.colorScheme.secondary
    val linked: AnnotatedString = remember(text, mentions, color) {
        buildAnnotatedString {
            append(text)
            mentionRanges(text, mentions).forEach { (range, username) ->
                addLink(
                    LinkAnnotation.Clickable(username, TextLinkStyles(SpanStyle(color = color))) { onUser(username) },
                    range.first,
                    range.last + 1,
                )
            }
        }
    }
    Text(linked, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** "Just now" or "5 min. ago", in the app's language. */
@Composable
fun timeAgo(time: Instant): String {
    val locale = LocalLocale.current
    val justNow = stringResource(R.string.just_now)
    return remember(time, locale) {
        // Also when the phone's clock is behind the server's.
        if (System.currentTimeMillis() - time.toEpochMilli() < DateUtils.MINUTE_IN_MILLIS) return@remember justNow
        DateUtils.getRelativeTimeSpanString(
            time.toEpochMilli(),
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }
}

/** 1414 as "1,414" and 68500 as "68.5K", in the app's language: exact below 10,000, like Instagram. */
@Composable
fun compactNumber(value: Int): String {
    val locale = LocalLocale.current.platformLocale
    return remember(value, locale) { compactNumber(value, locale) }
}

fun compactNumber(value: Int, locale: java.util.Locale): String = if (value < 10_000) {
    java.text.NumberFormat.getIntegerInstance(locale).format(value)
} else {
    CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
        .apply { maximumSignificantDigits = 3 }
        .format(value)
}
