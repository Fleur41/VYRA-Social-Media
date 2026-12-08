package com.vyra.core.network

import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import javax.inject.Qualifier

/** Marks the client that downloads photos and videos. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MediaDownloads

/**
 * Photos and videos in chats need the session's token. Others come from storage elsewhere, which must
 * never get it, also not when our server forwards a download there.
 */
internal fun OkHttpClient.forMedia(baseUrl: String, bearer: BearerInterceptor, refresh: RefreshAuthenticator): OkHttpClient {
    val api = baseUrl.toHttpUrl()
    fun HttpUrl.isOurs() =
        scheme == api.scheme && host == api.host && port == api.port && encodedPath.startsWith("/api/")
    val builder = newBuilder()
    builder.interceptors().clear()
    return builder
        .addInterceptor(
            Interceptor { chain ->
                if (chain.request().url.isOurs()) bearer.intercept(chain) else chain.proceed(chain.request())
            },
        )
        .authenticator(
            Authenticator { route, response ->
                if (response.request.url.isOurs()) refresh.authenticate(route, response) else null
            },
        )
        .build()
}
