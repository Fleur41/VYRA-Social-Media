package com.vyra.core.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.InputStream

/** A video sent straight from storage, because it may be too big for memory. [onProgress] goes from 0 to 1. */
class VideoBody(
    private val mimeType: String,
    private val size: Long,
    private val open: () -> InputStream,
    private val onProgress: (Float) -> Unit,
) : RequestBody() {
    override fun contentType() = mimeType.toMediaType()

    override fun contentLength() = size

    /** Also runs again from the start when the request is repeated with a new token. */
    override fun writeTo(sink: BufferedSink) {
        open().source().use { source ->
            var sent = 0L
            while (true) {
                val read = source.read(sink.buffer, CHUNK)
                if (read == -1L) break
                sink.emitCompleteSegments()
                sent += read
                if (size > 0) onProgress((sent.toFloat() / size).coerceAtMost(1f))
            }
        }
    }

    private companion object {
        const val CHUNK = 64 * 1024L
    }
}
