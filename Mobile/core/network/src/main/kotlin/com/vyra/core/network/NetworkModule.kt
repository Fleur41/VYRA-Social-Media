package com.vyra.core.network

import android.os.Build
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object NetworkModule {

    @Provides
    @Singleton
    fun moshi(): Moshi = Moshi.Builder().build()

    /** The base client, without a session. The signed-in client shares its connections. */
    @Provides
    @Singleton
    fun okHttp(config: AppConfig): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(deviceHeaders(config))
        .apply {
            if (config.logNetwork) {
                // BASIC logs the method, path and status: never headers or bodies, which hold secrets.
                addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
            }
        }
        .build()

    @Provides
    @Singleton
    fun publicApi(config: AppConfig, client: OkHttpClient, moshi: Moshi): PublicApi =
        retrofit(config, client, moshi).create()

    @Provides
    @Singleton
    fun accountApi(
        config: AppConfig,
        client: OkHttpClient,
        moshi: Moshi,
        bearer: BearerInterceptor,
        refresh: RefreshAuthenticator,
    ): AccountApi = retrofit(config, client.withSession(bearer, refresh), moshi).create()

    private fun retrofit(config: AppConfig, client: OkHttpClient, moshi: Moshi) = Retrofit.Builder()
        .baseUrl(config.baseUrl)
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    /** Names this device in "Where you're signed in". Header values must be plain ASCII. */
    private fun deviceHeaders(config: AppConfig) = Interceptor { chain ->
        val device = Build.MODEL.orEmpty().filter { it in ' '..'~' }.take(80).ifBlank { "Android" }
        chain.proceed(
            chain.request().newBuilder()
                .header("X-Device-Name", device)
                .header("X-Platform", "android")
                .header("X-App-Version", config.versionName)
                .build(),
        )
    }
}

internal fun OkHttpClient.withSession(bearer: BearerInterceptor, refresh: RefreshAuthenticator) =
    newBuilder().addInterceptor(bearer).authenticator(refresh).build()
