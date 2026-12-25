package com.vyra.core.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CapturesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `only its own files are deleted when a form closes`() {
        val first = Captures(folder.root)
        val second = Captures(folder.root)
        val photo = first.newFile(isVideo = false).apply { writeText("a") }
        val video = second.newFile(isVideo = true).apply { writeText("b") }
        assertEquals("jpg", photo.extension)
        assertEquals("mp4", video.extension)
        first.clear()
        assertEquals(listOf(video), folder.root.listFiles()?.toList())
    }

    @Test fun `files left behind go after a day`() {
        val old = folder.newFile("old.jpg").apply { setLastModified(System.currentTimeMillis() - Captures.KEEP_MS - 60_000) }
        val recent = folder.newFile("recent.jpg")
        Captures(folder.root)
        assertEquals(false, old.exists())
        assertEquals(true, recent.exists())
    }
}
