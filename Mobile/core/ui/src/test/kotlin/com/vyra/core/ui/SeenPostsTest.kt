package com.vyra.core.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeenPostsTest {
    @Test fun `half of it has to show`() {
        assertTrue(isMostlyInView(top = -500, height = 1000, start = 0, end = 2000))
        assertFalse(isMostlyInView(top = -501, height = 1000, start = 0, end = 2000))
        assertFalse(isMostlyInView(top = 1600, height = 1000, start = 0, end = 2000))
        assertFalse(isMostlyInView(top = 2000, height = 1000, start = 0, end = 2000))
    }

    @Test fun `one taller than the list counts when it fills half of it`() {
        assertTrue(isMostlyInView(top = -2000, height = 6000, start = 0, end = 2000))
        assertFalse(isMostlyInView(top = 1500, height = 6000, start = 0, end = 2000))
    }

    @Test fun `only what stays for a second is reported, once`() = runTest {
        val shown = MutableStateFlow(setOf("a", "b"))
        val seen = mutableListOf<String>()
        val job = launch { shown.reportStaying { seen += it } }
        runCurrent()
        advanceTimeBy(600)
        shown.value = setOf("b", "c")
        advanceTimeBy(500)
        assertEquals(listOf("b"), seen)
        advanceTimeBy(5_000)
        assertEquals(listOf("b", "c"), seen)
        job.cancel()
    }
}
