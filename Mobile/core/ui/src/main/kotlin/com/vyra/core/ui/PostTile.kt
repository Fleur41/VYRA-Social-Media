package com.vyra.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vyra.core.data.Post
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VyraIcons

/**
 * A post in a grid: its first photo, or its words, filling [modifier]'s size. A mark in the corner says
 * it's a carousel, a video or (with [markReels]) a reel; [showViews] puts how often it was watched at the bottom.
 */
@Composable
fun PostTile(
    post: Post,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showViews: Boolean = false,
    markReels: Boolean = true,
) {
    val media = post.media.firstOrNull() ?: post.original?.media?.firstOrNull()
    val count = if (post.media.isEmpty()) post.original?.media?.size ?: 0 else post.media.size
    val caption = post.caption.ifBlank { post.original?.caption.orEmpty() }
    Box(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        if (media?.imageUrl != null) {
            RemoteImage(media.imageUrl, media.altText.ifBlank { caption }.ifBlank { null }, Modifier.fillMaxSize())
            val mark = when {
                post.isReel -> if (markReels) VyraIcons.Reels else null
                count > 1 -> VyraIcons.Carousel
                media.isVideo -> VyraIcons.Play
                else -> null
            }
            mark?.let { TileMark(it, Modifier.align(Alignment.TopEnd).padding(6.dp)) }
            val views = post.viewCount
            if (showViews && views != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                ) {
                    TileMark(VyraIcons.Play, Modifier)
                    Text(
                        compactNumber(views),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(shadow = TileShadow),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        } else {
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}

/** A small white icon that stays readable on light photos. */
@Composable
private fun TileMark(icon: ImageVector, modifier: Modifier) {
    Box(modifier) {
        Icon(icon, null, tint = Color.Black.copy(alpha = 0.35f), modifier = Modifier.size(18.dp).offset(0.5.dp, 0.5.dp))
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

private val TileShadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), blurRadius = 3f)
