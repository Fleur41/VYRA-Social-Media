package com.vyra.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CompactNumberTest {
    @Test fun `exact below ten thousand, like Instagram`() {
        assertEquals("991", compactNumber(991, Locale.US))
        assertEquals("1,414", compactNumber(1414, Locale.US))
        assertEquals("9,999", compactNumber(9999, Locale.US))
    }
}
