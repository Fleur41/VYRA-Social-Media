package com.vyra.feature.explore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreGridTest {
    @Test fun `every five posts make a block, and a short last block still shows`() {
        assertEquals(0, blockCount(0))
        assertEquals(1, blockCount(1))
        assertEquals(1, blockCount(5))
        assertEquals(2, blockCount(6))
    }

    @Test fun `the tall tile swaps sides block by block`() {
        assertFalse(tallOnLeft(0))
        assertTrue(tallOnLeft(1))
        assertFalse(tallOnLeft(2))
    }

    @Test fun `at the end, leftovers after the last full block become squares`() {
        assertEquals(0, mosaicBlocks(3, ended = true))
        assertEquals(1, mosaicBlocks(7, ended = true))
        assertEquals(2, mosaicBlocks(7, ended = false))
    }
}
