package com.vyra.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Rows of squares, `true` for dark. Made on the phone, so what it says goes nowhere. */
internal fun qrCode(text: String): List<List<Boolean>> {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    return List(matrix.height) { y -> List(matrix.width) { x -> matrix[x, y].toInt() == 1 } }
}

/** Dark on white in both themes: many scanners can't read the opposite. */
@Composable
internal fun QrCode(text: String, description: String, size: Dp, modifier: Modifier = Modifier) {
    val rows = remember(text) { qrCode(text) }
    Canvas(
        modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .semantics {
                contentDescription = description
                role = Role.Image
            },
    ) {
        // Whole pixels, so no light lines show between the squares.
        val square = (this.size.width / (rows.size + 2 * QUIET)).toInt().toFloat()
        val start = ((this.size.width - square * rows.size) / 2).toInt().toFloat()
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                if (dark) drawRect(Color.Black, Offset(start + x * square, start + y * square), Size(square, square))
            }
        }
    }
}

/** The empty border scanners need, in squares. */
private const val QUIET = 4
