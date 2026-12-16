package com.vyra.feature.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.vyra.core.data.Post
import com.vyra.core.ui.PostTile

/** Explore's grid comes in blocks of five: one tall tile beside four squares. */
internal const val BLOCK = 5

private val GAP = 2.dp

internal fun blockCount(itemCount: Int) = (itemCount + BLOCK - 1) / BLOCK

/**
 * How many mosaic blocks to draw. While more posts may come, a block that isn't full yet waits as one;
 * at the end of the list, what's left after the last full block goes in plain rows of squares.
 */
internal fun mosaicBlocks(itemCount: Int, ended: Boolean) = if (ended) itemCount / BLOCK else blockCount(itemCount)

/** The tall tile swaps sides from one block to the next, so the grid doesn't look like columns. */
internal fun tallOnLeft(block: Int) = block % 2 == 1

/**
 * Explore's mosaic: in each block of five the first is tall, two rows high, the other four are squares.
 * [compact] makes every tile a square, as in search results and on a tag's page.
 */
internal fun LazyListScope.postGrid(
    items: LazyPagingItems<Post>,
    keyPrefix: String,
    compact: Boolean = false,
    onPost: (String) -> Unit,
) {
    val blocks = if (compact) 0 else mosaicBlocks(items.itemCount, items.loadState.append.endOfPaginationReached)
    items(blocks, key = { "$keyPrefix-block-$it" }) { block ->
        val first = block * BLOCK
        val at = { offset: Int -> (first + offset).takeIf { it < items.itemCount }?.let { items[it] } }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = GAP)) {
            val cell = (maxWidth - GAP * 2) / 3
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                val tall = @Composable { Box(Modifier.size(cell, cell * 2 + GAP)) { at(0)?.let { Tile(it, onPost) } } }
                if (tallOnLeft(block)) tall()
                Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                    for (row in 0 until 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                            for (column in 0 until 2) {
                                Box(Modifier.size(cell)) { at(1 + row * 2 + column)?.let { Tile(it, onPost) } }
                            }
                        }
                    }
                }
                if (!tallOnLeft(block)) tall()
            }
        }
    }
    val from = blocks * BLOCK
    val rows = (items.itemCount - from + 2) / 3
    items(rows, key = { "$keyPrefix-row-$it" }) { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = GAP), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            for (column in 0 until 3) {
                val index = from + row * 3 + column
                Box(Modifier.weight(1f)) {
                    if (index < items.itemCount) items[index]?.let { Square(it, onPost) }
                }
            }
        }
    }
}

/** Fills its box: every tile's box here has a fixed size. */
@Composable
private fun Tile(post: Post, onPost: (String) -> Unit) {
    PostTile(post, onClick = { onPost(post.id) }, modifier = Modifier.fillMaxSize(), showViews = post.isReel)
}

@Composable
private fun Square(post: Post, onPost: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(Modifier.size(maxWidth)) { Tile(post, onPost) }
    }
}
