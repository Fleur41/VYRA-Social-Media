package com.vyra.core.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoRectTest {
    private val square = Size(100f, 100f)

    @Test fun `a whole photo leaves bars beside or above it`() {
        assertEquals(Rect(0f, 25f, 100f, 75f), photoRect(square, ratio = 2f, fills = false))
        assertEquals(Rect(25f, 0f, 75f, 100f), photoRect(square, ratio = 0.5f, fills = false))
    }

    @Test fun `a photo that fills the box goes over its edges`() {
        assertEquals(Rect(-50f, 0f, 150f, 100f), photoRect(square, ratio = 2f, fills = true))
        assertEquals(Rect(0f, -50f, 100f, 150f), photoRect(square, ratio = 0.5f, fills = true))
    }
}
