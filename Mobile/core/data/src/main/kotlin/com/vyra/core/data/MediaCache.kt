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
import java.io.File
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

    suspend fun clear() = withContext(Dispatchers.IO) {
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

        /** For composables, which can't have it injected. */
        fun of(context: Context): MediaCache =
            EntryPointAccessors.fromApplication(context, Access::class.java).mediaCache()
    }
}
