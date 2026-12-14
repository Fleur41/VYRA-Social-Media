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
 * VYRA's own line icons for the post actions: thin, rounded outlines on a 24-unit grid. Icon tints them,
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
