@file:OptIn(UnstableApi::class)

package com.vyra.core.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.vyra.core.network.MediaDownloads
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Photos and videos kept on the phone, so they don't download twice. */
@Singleton
class MediaCache @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:MediaDownloads private val client: OkHttpClient,
) {
    private val downloads by lazy { DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client)) }

    private val videos by lazy {
        SimpleCache(
            File(context.cacheDir, "videos"),
            LeastRecentlyUsedCacheEvictor(MAX_VIDEO_BYTES),
            StandaloneDatabaseProvider(context),
        )
    }

    /** Where players read a video from: the phone if it's there, else the server. */
    fun videoSource(url: String): DataSource.Factory = if (isPrivateMedia(url)) downloads else cached

    private val cached: DataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(videos)
            .setUpstreamDataSourceFactory(downloads)
            // Links to private media are signed and change: the cache ignores the signature.
            .setCacheKeyFactory { it.uri.buildUpon().clearQuery().build().toString() }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun newImageLoader(): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
        .build()

    /**
     * A file from a chat, downloaded so another app can open it. It stays only briefly: older ones go
     * with the next download, and all of them when signing out. `null` if it couldn't be downloaded.
     */
    suspend fun chatFile(id: String, url: String, name: String): File? = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, CHAT_FILES)
        val now = System.currentTimeMillis()
        folder.listFiles()?.filter { now - it.lastModified() > KEEP_FILES_MS }?.forEach { it.deleteRecursively() }
        // Its own folder, so the file keeps the name the sender gave it.
        val file = File(File(folder, id.filter(Char::isLetterOrDigit).ifEmpty { "file" }), safeName(name))
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) return@withContext null
                file.parentFile?.mkdirs()
                file.outputStream().use { body.byteStream().copyTo(it) }
            }
            file.setLastModified(now)
            file
        } catch (_: IOException) {
            file.delete()
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        File(context.cacheDir, CHAT_FILES).deleteRecursively()
        File(context.cacheDir, ContentDocumentReader.RECORDINGS).deleteRecursively()
        File(context.cacheDir, Captures.FOLDER).deleteRecursively()
        videos.keys.toList().forEach(videos::removeResource)
        SingletonImageLoader.get(context).run {
            memoryCache?.clear()
            diskCache?.clear()
        }
        Unit
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Access {
        fun mediaCache(): MediaCache
    }

    companion object {
        /** Photos and videos from chats are never saved on the phone: someone may unsend them. */
        fun isPrivateMedia(url: String) = "/messages/attachments/" in url

        private const val MAX_VIDEO_BYTES = 200L * 1024 * 1024
        private const val CHAT_FILES = "chat-files"
        private const val KEEP_FILES_MS = 60 * 60 * 1000L

        /** Names come from other people's phones. */
        internal fun safeName(name: String): String {
            val cleaned = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
                .trim('.', ' ')
                .take(120)
            return cleaned.ifEmpty { "file" }
        }

        /** For composables, which can't have it injected. */
        fun of(context: Context): MediaCache =
            EntryPointAccessors.fromApplication(context, Access::class.java).mediaCache()
    }
}
