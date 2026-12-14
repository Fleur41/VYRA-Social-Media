package com.vyra.core.data

import android.content.Context
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.vyra.core.network.CHAT_FILE_TYPES
import com.vyra.core.network.VideoBody
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject

/** A document or a voice recording on the phone, chosen to be sent. */
class LocalDocument(
    val name: String,
    val mimeType: String,
    /** In bytes; -1 if unknown. */
    val size: Long,
    private val open: () -> InputStream,
) {
    internal fun body() = VideoBody(mimeType, size, open) {}

    /** Found before uploading, to save the wait. The server has the last word. */
    fun problem(isVoice: Boolean): FileProblem? = when {
        isVoice -> if (size > MAX_VOICE_BYTES) FileProblem.TOO_LARGE else null
        mimeType !in CHAT_FILE_TYPES -> FileProblem.FORMAT
        size > MAX_FILE_BYTES -> FileProblem.TOO_LARGE
        else -> null
    }

    companion object {
        const val MAX_FILE_MEGABYTES = 25
        private const val MAX_FILE_BYTES = MAX_FILE_MEGABYTES * 1024L * 1024
        private const val MAX_VOICE_BYTES = 10 * 1024L * 1024
    }
}

enum class FileProblem { UNREADABLE, FORMAT, TOO_LARGE }

interface DocumentReader {
    /** `null` if unreadable. Recordings are files of this app, which Android doesn't know the type of. */
    suspend fun read(uri: String, mimeType: String? = null): LocalDocument?

    /** Where a new voice recording goes. */
    fun newRecording(): File

    /** Deletes a recording once it's sent or thrown away; anything else is left alone. */
    fun forget(uri: String)
}

internal class ContentDocumentReader @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : DocumentReader {
    private val resolver = context.contentResolver
    private val recordings get() = File(context.cacheDir, RECORDINGS).apply { mkdirs() }

    override suspend fun read(uri: String, mimeType: String?): LocalDocument? = withContext(Dispatchers.IO) {
        val address = uri.toUri()
        try {
            val size = resolver.openAssetFileDescriptor(address, "r")?.use { it.length } ?: return@withContext null
            LocalDocument(
                name = name(uri) ?: return@withContext null,
                mimeType = mimeType ?: resolver.getType(address).orEmpty(),
                size = size,
                open = { resolver.openInputStream(address) ?: throw FileNotFoundException(uri) },
            )
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun name(uri: String): String? {
        val address = uri.toUri()
        if (address.scheme == "file") return address.lastPathSegment
        return resolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { row ->
            if (row.moveToFirst()) row.getString(0) else null
        }?.takeIf { it.isNotBlank() } ?: address.lastPathSegment
    }

    override fun newRecording() = File(recordings, "voice-${System.currentTimeMillis()}.m4a")

    override fun forget(uri: String) {
        val address = uri.toUri()
        val file = address.path?.let(::File) ?: return
        if (address.scheme == "file" && file.parentFile?.canonicalPath == recordings.canonicalPath) file.delete()
    }

    companion object {
        /** Left behind only if the app closed while sending; emptied when signing out. */
        const val RECORDINGS = "voice"
    }
}
