package com.vyra.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Photos and videos made with the app's own camera. They stay in the app's cache, never in the phone's gallery, until
 * the form they were made for closes: what's shared or saved as a draft has its own copy by then.
 */
class Captures internal constructor(private val folder: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

    private val made = mutableListOf<File>()

    init {
        // Left behind when Android closed the app in the middle of a form.
        val old = System.currentTimeMillis() - KEEP_MS
        folder.listFiles().orEmpty().filter { it.lastModified() < old }.forEach { it.delete() }
    }

    /** An empty place for the camera to write to. */
    fun newFile(isVideo: Boolean): File {
        folder.mkdirs()
        return File(folder, "${UUID.randomUUID()}.${if (isVideo) "mp4" else "jpg"}").also { made += it }
    }

    /** Deletes what was made since this was created. */
    fun clear() {
        made.forEach { it.delete() }
        made.clear()
    }

    internal companion object {
        const val FOLDER = "captures"
        const val KEEP_MS = 24 * 60 * 60 * 1000L
    }
}
