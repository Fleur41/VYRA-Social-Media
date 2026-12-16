package com.vyra.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * VYRA's own line icons for post actions and profile tabs: thin, rounded outlines on a 24-unit grid. Icon tints them,
 * so the colour here doesn't matter.
 */
object VyraIcons {
    /** A round speech bubble with its tail at the bottom right. */
    val Comment: ImageVector by lazy {
        lineIcon("Comment") {
            moveTo(20.3f, 16.6f)
            arcTo(9.3f, 9.3f, 0f, isMoreThanHalf = true, isPositiveArc = false, 16.6f, 20.3f)
            lineTo(21.5f, 21.5f)
            close()
        }
    }

    /** Two arrows chasing each other round a rounded square. */
    val Repost: ImageVector by lazy {
        lineIcon("Repost") {
            // Top: up the left side, then right to an arrowhead.
            moveTo(4.5f, 11.5f)
            verticalLineTo(9f)
            arcTo(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 7.5f, 6f)
            horizontalLineTo(19f)
            moveTo(16f, 3f)
            lineTo(19f, 6f)
            lineTo(16f, 9f)
            // Bottom: down the right side, then left to an arrowhead.
            moveTo(19.5f, 12.5f)
            verticalLineTo(15f)
            arcTo(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 16.5f, 18f)
            horizontalLineTo(5f)
            moveTo(8f, 21f)
            lineTo(5f, 18f)
            lineTo(8f, 15f)
        }
    }

    /** A paper plane with a flat top, folded down the middle. */
    val Send: ImageVector by lazy {
        lineIcon("Send") {
            moveTo(2.5f, 3.5f)
            lineTo(21.5f, 3.5f)
            lineTo(11.9f, 20.5f)
            lineTo(9.5f, 10.4f)
            close()
            moveTo(9.5f, 10.4f)
            lineTo(21.5f, 3.5f)
        }
    }

    val Save: ImageVector by lazy { lineIcon("Save") { bookmark() } }

    val Saved: ImageVector by lazy { lineIcon("Saved", filled = true) { bookmark() } }

    /** Profile tab for everything posted: a three-by-three grid in a rounded square. */
    val Grid: ImageVector by lazy {
        lineIcon("Grid") {
            roundedSquare(3.5f, 3.5f, 20.5f, 20.5f, 2.5f)
            moveTo(9.17f, 3.5f)
            verticalLineTo(20.5f)
            moveTo(14.83f, 3.5f)
            verticalLineTo(20.5f)
            moveTo(3.5f, 9.17f)
            horizontalLineTo(20.5f)
            moveTo(3.5f, 14.83f)
            horizontalLineTo(20.5f)
        }
    }

    /** Profile tab for reels: a screen with a slanted band along the top and a play mark. */
    val Reels: ImageVector by lazy {
        lineIcon("Reels") {
            roundedSquare(3f, 3f, 21f, 21f, 4f)
            moveTo(3f, 8f)
            horizontalLineTo(21f)
            moveTo(9f, 3.2f)
            lineTo(11.5f, 8f)
            moveTo(14.5f, 3.2f)
            lineTo(17f, 8f)
            moveTo(10.2f, 11.6f)
            verticalLineTo(17.4f)
            lineTo(15.2f, 14.5f)
            close()
        }
    }

    /** Profile tab for posts someone was tagged in: a person inside a rounded frame. */
    val Tagged: ImageVector by lazy {
        lineIcon("Tagged") {
            roundedSquare(3f, 3f, 21f, 21f, 3f)
            // Head.
            moveTo(12f, 6.8f)
            arcTo(2.7f, 2.7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 12.2f)
            arcTo(2.7f, 2.7f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 6.8f)
            close()
            // Shoulders, down to the frame.
            moveTo(6.5f, 21f)
            curveTo(6.8f, 17.6f, 9f, 15.4f, 12f, 15.4f)
            curveTo(15f, 15.4f, 17.2f, 17.6f, 17.5f, 21f)
        }
    }

    /** Three lines, for the menu on your own profile. */
    val Menu: ImageVector by lazy {
        lineIcon("Menu") {
            moveTo(3.5f, 6f)
            horizontalLineTo(20.5f)
            moveTo(3.5f, 12f)
            horizontalLineTo(20.5f)
            moveTo(3.5f, 18f)
            horizontalLineTo(20.5f)
        }
    }

    /** A post with several photos: two cards, one behind the other. Filled, to sit on photos. */
    val Carousel: ImageVector by lazy {
        lineIcon("Carousel", filled = true) {
            roundedSquare(3f, 7f, 17f, 21f, 2f)
            moveTo(7f, 4.5f)
            arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 8.5f, 3f)
            horizontalLineTo(19.5f)
            arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 21f, 4.5f)
            verticalLineTo(15.5f)
            arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, 19.5f, 17f)
        }
    }

    /** Make something new: a plus in a rounded square. */
    val Create: ImageVector by lazy {
        lineIcon("Create") {
            roundedSquare(3f, 3f, 21f, 21f, 5f)
            moveTo(12f, 7.5f)
            verticalLineTo(16.5f)
            moveTo(7.5f, 12f)
            horizontalLineTo(16.5f)
        }
    }

    /** A play mark, before a reel's view count. */
    val Play: ImageVector by lazy {
        lineIcon("Play") {
            moveTo(7f, 4.5f)
            verticalLineTo(19.5f)
            lineTo(19.5f, 12f)
            close()
        }
    }

    private fun PathBuilder.roundedSquare(left: Float, top: Float, right: Float, bottom: Float, r: Float) {
        moveTo(left + r, top)
        horizontalLineTo(right - r)
        arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, right, top + r)
        verticalLineTo(bottom - r)
        arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, right - r, bottom)
        horizontalLineTo(left + r)
        arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, left, bottom - r)
        verticalLineTo(top + r)
        arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, left + r, top)
        close()
    }

    private fun PathBuilder.bookmark() {
        moveTo(19f, 21f)
        lineTo(12f, 14.6f)
        lineTo(5f, 21f)
        verticalLineTo(3.5f)
        horizontalLineTo(19f)
        close()
    }

    private fun lineIcon(name: String, filled: Boolean = false, draw: PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = draw,
        ).build()
}
