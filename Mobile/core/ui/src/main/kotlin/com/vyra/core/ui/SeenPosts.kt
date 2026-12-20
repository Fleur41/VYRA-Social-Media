package com.vyra.core.ui

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The content type that posts need in a list for [ReportSeen]; their key is the post's id. */
const val POST_CONTENT = "post"

private const val SEEN_AFTER_MS = 1_000L

/**
 * Calls [onSeen] with the id of each post in [list] that stays at least half in view for a second, which is
 * when the server counts it as seen. Scrolling past doesn't count, and neither does a list behind another screen.
 */
@Composable
fun ReportSeen(list: LazyListState, onSeen: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val seen by rememberUpdatedState(onSeen)
    LaunchedEffect(list, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { list.layoutInfo.postsInView() }.reportStaying { seen(it) }
        }
    }
}

/** Each id once for every time it comes into view and stays. */
internal suspend fun Flow<Set<String>>.reportStaying(onSeen: (String) -> Unit) = coroutineScope {
    val waiting = mutableMapOf<String, Job>()
    distinctUntilChanged().collect { shown ->
        (waiting.keys - shown).forEach { waiting.remove(it)?.cancel() }
        (shown - waiting.keys).forEach { id ->
            waiting[id] = launch {
                delay(SEEN_AFTER_MS)
                onSeen(id)
            }
        }
    }
}

private fun LazyListLayoutInfo.postsInView(): Set<String> = visibleItemsInfo
    .filter { it.contentType == POST_CONTENT && isMostlyInView(it.offset, it.size, viewportStartOffset, viewportEndOffset) }
    .mapNotNullTo(mutableSetOf()) { it.key as? String }

/** Half of it shows, or it's so tall that it fills half of the list. */
internal fun isMostlyInView(top: Int, height: Int, start: Int, end: Int): Boolean {
    val shown = minOf(top + height, end) - maxOf(top, start)
    return shown > 0 && (shown * 2 >= height || shown * 2 >= end - start)
}
