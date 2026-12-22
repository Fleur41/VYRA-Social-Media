package com.vyra.core.data

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import com.vyra.core.network.VideoBody
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject

/** A video on the phone, chosen to be shared. */
class LocalVideo(
    val mimeType: String,
    /** In bytes; -1 if unknown. */
    val size: Long,
    val seconds: Double,
    internal val open: () -> InputStream,
) {
    internal fun body(onProgress: (Float) -> Unit) = VideoBody(mimeType, size, open, onProgress)

    /** Found before uploading, to save the wait. The server has the last word. */
    fun problem(maxSeconds: Int): VideoProblem? = when {
        mimeType !in TYPES -> VideoProblem.FORMAT
        seconds > maxSeconds -> VideoProblem.TOO_LONG
        size > MAX_BYTES -> VideoProblem.TOO_LARGE
        else -> null
    }

    companion object {
        const val MAX_STORY_SECONDS = 60
        const val MAX_REEL_SECONDS = 180
        const val MAX_MEGABYTES = 200
        private const val MAX_BYTES = MAX_MEGABYTES * 1024L * 1024
        private val TYPES = VIDEO_TYPES.values
    }
}

/** What the server accepts, by the ending the app gives its copies. */
internal val VIDEO_TYPES = mapOf("mp4" to "video/mp4", "mov" to "video/quicktime", "webm" to "video/webm")

enum class VideoProblem { UNREADABLE, FORMAT, TOO_LONG, TOO_LARGE }

interface VideoReader {
    fun isVideo(uri: String): Boolean

    /** `null` if unreadable. */
    suspend fun read(uri: String): LocalVideo?
}

internal class ContentVideoReader @Inject constructor(@param:ApplicationContext private val context: Context) : VideoReader {
    private val resolver = context.contentResolver

    override fun isVideo(uri: String) = typeOf(uri)?.startsWith("video/") == true

    /** The app's own copies are plain files, which Android keeps no type for. */
    private fun typeOf(uri: String): String? =
        if (uri.startsWith("file:")) VIDEO_TYPES[uri.substringAfterLast('.')] else resolver.getType(uri.toUri())

    override suspend fun read(uri: String): LocalVideo? = withContext(Dispatchers.IO) {
        val address = uri.toUri()
        try {
            val size = resolver.openAssetFileDescriptor(address, "r")?.use { it.length } ?: return@withContext null
            LocalVideo(
                mimeType = typeOf(uri).orEmpty(),
                size = size,
                seconds = seconds(uri) ?: return@withContext null,
                open = { resolver.openInputStream(address) ?: throw FileNotFoundException(uri) },
            )
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun seconds(uri: String): Double? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri.toUri())
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }
        } catch (_: RuntimeException) {
            // What it throws for a broken file.
            null
        } finally {
            retriever.release()
        }
    }
}
