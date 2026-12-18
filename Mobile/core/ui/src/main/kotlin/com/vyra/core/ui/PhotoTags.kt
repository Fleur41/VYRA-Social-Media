package com.vyra.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A name on a photo; [x] and [y] are 0–1 on the photo itself, whatever part of it is on screen. */
data class PlacedTag(val username: String, val x: Float, val y: Float)

/** Where a whole photo of this [ratio] lies in [box]: inside it, or, when it fills the box, partly outside. */
fun photoRect(box: Size, ratio: Float, fills: Boolean): Rect {
    val widerThanBox = ratio > box.width / box.height
    val size = if (widerThanBox != fills) Size(box.width, box.width / ratio) else Size(box.height * ratio, box.height)
    return Rect(Offset((box.width - size.width) / 2, (box.height - size.height) / 2), size)
}

/** Names over a photo, each just under its point and always whole inside the box. Goes over the photo, at its size. */
@Composable
fun PhotoTags(tags: List<PlacedTag>, ratio: Float, fills: Boolean, onTag: (String) -> Unit, modifier: Modifier = Modifier) {
    Layout(
        content = {
            tags.forEach { tag ->
                Text(
                    tag.username,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .clickable(role = Role.Button) { onTag(tag.username) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val photo = photoRect(Size(width.toFloat(), height.toFloat()), ratio, fills)
        val names = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        layout(width, height) {
            names.forEachIndexed { index, name ->
                val tag = tags[index]
                val left = photo.left + tag.x * photo.width - name.width / 2f
                val top = photo.top + tag.y * photo.height
                name.place(
                    left.roundToInt().coerceIn(0, (width - name.width).coerceAtLeast(0)),
                    top.roundToInt().coerceIn(0, (height - name.height).coerceAtLeast(0)),
                )
            }
        }
    }
}
