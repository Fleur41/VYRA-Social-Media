package com.vyra.feature.create

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import kotlin.math.abs

/** A photo or video in the strip. */
internal data class StripItem(val key: String, val image: String?, val altText: String, val isVideo: Boolean = false)

private val TILE_WIDTH = 224.dp
private val TILE_HEIGHT = 280.dp // 4:5, the shape most posts are shown in

/** The post's photos, big and in the order they'll show. Holding one lifts it, to drag it to another place. */
@Composable
internal fun MediaStrip(
    items: List<StripItem>,
    enabled: Boolean,
    canAdd: Boolean,
    onAdd: () -> Unit,
    /** `null` on phones without a camera. */
    onCamera: (() -> Unit)?,
    /** `null` when what's here has to stay, as a reel's video does. */
    onRemove: ((String) -> Unit)?,
    /** Moves one to another place, counted from 0. */
    onMove: ((String, Int) -> Unit)?,
    onDescribe: (String) -> Unit,
) {
    val list = rememberLazyListState()
    val move by rememberUpdatedState(onMove)
    val count by rememberUpdatedState(items.size)
    val drag = remember(list) { StripDrag(list, count = { count }) { key, to -> move?.invoke(key, to) } }
    val haptics = LocalHapticFeedback.current
    val movable = enabled && onMove != null && items.size > 1
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(drag.key) { if (drag.key != null) drag.scrollAtEdges(edge) }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = drag.key == null,
        modifier = if (!movable) {
            Modifier
        } else {
            Modifier.pointerInput(drag) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { if (drag.start(it.x)) haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDragEnd = drag::stop,
                    onDragCancel = drag::stop,
                ) { change, amount ->
                    change.consume()
                    drag.by(amount.x)
                }
            }
        },
    ) {
        itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
            val lifted = drag.key == item.key
            MediaTile(
                item = item,
                place = stringResource(R.string.media_place, index + 1, items.size),
                enabled = enabled,
                onRemove = onRemove,
                onDescribe = onDescribe,
                onEarlier = if (movable && index > 0) ({ onMove(item.key, index - 1) }) else null,
                onLater = if (movable && index < items.lastIndex) ({ onMove(item.key, index + 1) }) else null,
                // The one under the finger follows it; the others slide out of its way.
                modifier = if (lifted) {
                    Modifier.zIndex(1f).graphicsLayer {
                        translationX = drag.shift
                        scaleX = LIFTED
                        scaleY = LIFTED
                    }
                } else {
                    Modifier.animateItem()
                },
            )
        }
        if (canAdd) {
            item(key = "add") {
                AddTile(Icons.Outlined.AddPhotoAlternate, R.string.add_photos, if (items.isEmpty()) TILE_WIDTH else TILE_WIDTH / 2, enabled, onAdd)
            }
            if (onCamera != null) {
                item(key = "camera") { AddTile(Icons.Outlined.PhotoCamera, R.string.camera_take_photo, TILE_WIDTH / 2, enabled, onCamera) }
            }
        }
    }
    if (onMove != null && items.size > 1) StripNote(R.string.media_move_hint)
}

@Composable
internal fun StripNote(@StringRes text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
)

private const val LIFTED = 1.04f

/** The tile being dragged. The tiles that can move are the first [count] of the list. */
private class StripDrag(private val list: LazyListState, private val count: () -> Int, private val move: (String, Int) -> Unit) {
    var key by mutableStateOf<String?>(null)
        private set

    /** Where the tile was when it was lifted, and how far the finger went since. */
    private var from by mutableFloatStateOf(0f)
    private var dragged by mutableFloatStateOf(0f)
    private var finger = 0f

    private val tiles get() = list.layoutInfo.visibleItemsInfo.filter { it.index < count() }
    private val tile get() = tiles.find { it.key == key }

    /** How far to draw the tile from its place in the list. */
    val shift: Float get() = tile?.let { from + dragged - it.offset } ?: 0f

    fun start(x: Float): Boolean {
        finger = x + list.layoutInfo.viewportStartOffset
        val found = tiles.find { finger.toInt() in it.offset..it.offset + it.size } ?: return false
        from = found.offset.toFloat()
        dragged = 0f
        key = found.key as String
        return true
    }

    fun by(amount: Float) {
        if (key == null) return
        finger += amount
        dragged += amount
        settle()
    }

    fun stop() {
        key = null
    }

    /** Takes the place the tile is nearest to. */
    private fun settle() {
        val tile = tile ?: return
        val middle = from + dragged + tile.size / 2f
        val target = tiles.minBy { abs(it.middle - middle) }
        if (target.key == tile.key) return
        // The list would otherwise scroll along with the tile it shows first.
        val first = list.firstVisibleItemIndex
        if (tile.index == first || target.index == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        move(tile.key as String, target.index)
    }

    /** Keeps going while the finger waits near the side it was dragged to. */
    suspend fun scrollAtEdges(edge: Float) {
        while (key != null) {
            withFrameNanos { }
            val info = list.layoutInfo
            val over = when {
                dragged > 0 -> (finger - (info.viewportEndOffset - edge)).coerceAtLeast(0f)
                else -> (finger - (info.viewportStartOffset + edge)).coerceAtMost(0f)
            }
            if (over != 0f && list.scrollBy(over.coerceIn(-edge, edge) * SCROLL_SPEED) != 0f) settle()
        }
    }

    private val LazyListItemInfo.middle get() = offset + size / 2f

    private companion object {
        /** Per frame, of how far the finger is into the edge. */
        const val SCROLL_SPEED = 0.2f
    }
}

@Composable
private fun AddTile(icon: ImageVector, @StringRes label: Int, width: Dp, enabled: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        modifier = Modifier
            .size(width, TILE_HEIGHT)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(32.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MediaTile(
    item: StripItem,
    place: String,
    enabled: Boolean,
    onRemove: ((String) -> Unit)?,
    onDescribe: (String) -> Unit,
    onEarlier: (() -> Unit)?,
    onLater: (() -> Unit)?,
    modifier: Modifier,
) {
    // Dragging isn't possible with a screen reader, so it offers these instead.
    val earlier = stringResource(R.string.media_move_earlier)
    val later = stringResource(R.string.media_move_later)
    val moves = listOfNotNull(
        onEarlier?.let { CustomAccessibilityAction(earlier) { it(); true } },
        onLater?.let { CustomAccessibilityAction(later) { it(); true } },
    )
    Box(modifier.size(TILE_WIDTH, TILE_HEIGHT).clip(RoundedCornerShape(12.dp))) {
        AsyncImage(
            model = item.image,
            contentDescription = listOf(place, item.altText).filter { it.isNotBlank() }.joinToString(". "),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .semantics { customActions = moves },
        )
        if (onRemove != null) {
            IconButton(onClick = { onRemove(item.key) }, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) {
                Box(Modifier.size(28.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), Alignment.Center) {
                    val label = if (item.isVideo) R.string.media_remove_video else R.string.remove_photo
                    Icon(Icons.Filled.Close, stringResource(label), Modifier.size(18.dp), tint = Color.White)
                }
            }
        }
        AltBadge(
            described = item.altText.isNotBlank(),
            isVideo = item.isVideo,
            enabled = enabled,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        ) { onDescribe(item.key) }
    }
}
