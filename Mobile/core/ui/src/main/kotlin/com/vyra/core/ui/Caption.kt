package com.vyra.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextDecoration

/**
 * A caption under a photo or video, like Instagram: the author's username in bold, then the text,
 * cut at [lines] lines with "… more" that shows the rest.
 */
@Composable
fun Caption(
    author: String,
    text: String,
    mentions: List<String>,
    onUser: (String) -> Unit,
    modifier: Modifier = Modifier,
    lines: Int = 2,
) {
    var expanded by rememberSaveable(author, text) { mutableStateOf(false) }
    // Where the text is cut to leave room for "… more"; -1 until measured, or when it all fits.
    var cut by remember(author, text) { mutableIntStateOf(NOT_MEASURED) }
    val linkColor = MaterialTheme.colorScheme.secondary
    val moreColor = MaterialTheme.colorScheme.onSurfaceVariant
    val more = stringResource(R.string.caption_more)
    val prefix = "$author "

    fun build(end: Int?): AnnotatedString = buildAnnotatedString {
        // Plain text that can be tapped, not a styled link: bold like Instagram's.
        withLink(LinkAnnotation.Clickable("author", plain(SpanStyle(fontWeight = FontWeight.SemiBold))) { onUser(author) }) {
            append(author)
        }
        append(" ")
        val shown = if (end == null) text else text.take(end).trimEnd()
        append(shown)
        mentionRanges(shown, mentions).forEach { (range, username) ->
            addLink(
                LinkAnnotation.Clickable(username, TextLinkStyles(SpanStyle(color = linkColor))) { onUser(username) },
                prefix.length + range.first,
                prefix.length + range.last + 1,
            )
        }
        if (end != null) {
            append("… ")
            withLink(LinkAnnotation.Clickable("more", plain(SpanStyle(color = moreColor))) { expanded = true }) {
                append(more)
            }
        }
    }

    when {
        expanded || cut == FITS -> Text(build(null), modifier = modifier)
        cut >= 0 -> Text(build(cut), maxLines = lines, modifier = modifier)
        // First pass: measure where line [lines] ends, then cut a little earlier for "… more".
        else -> Text(
            build(null),
            maxLines = lines,
            modifier = modifier,
            onTextLayout = { layout ->
                cut = if (!layout.hasVisualOverflow) {
                    FITS
                } else {
                    val lineEnd = layout.getLineEnd(lines - 1, visibleEnd = true) - prefix.length
                    (lineEnd - more.length - ROOM).coerceIn(0, text.length)
                }
            },
        )
    }
}

private fun plain(style: SpanStyle) = TextLinkStyles(style.copy(textDecoration = TextDecoration.None))

private const val NOT_MEASURED = -2
private const val FITS = -1

/** Characters given up for "… " and a little slack, so "more" stays on the last line. */
private const val ROOM = 4
