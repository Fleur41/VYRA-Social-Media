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
import javax.inject.Qualifier
import javax.inject.Singleton

/** Marks the client that sends the session's token. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
internal annotation class SignedIn

@Module
@InstallIn(SingletonComponent::class)
internal object NetworkModule {

    @Provides
    @Singleton
    fun moshi(): Moshi = Moshi.Builder().add(SendNulls).build()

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
    @SignedIn
    fun signedInRetrofit(
        config: AppConfig,
        client: OkHttpClient,
        moshi: Moshi,
        bearer: BearerInterceptor,
        refresh: RefreshAuthenticator,
    ): Retrofit = retrofit(config, client.withSession(bearer, refresh), moshi)

    @Provides
    @Singleton
    fun accountApi(@SignedIn retrofit: Retrofit): AccountApi = retrofit.create()

    @Provides
    @Singleton
    fun postApi(@SignedIn retrofit: Retrofit): PostApi = retrofit.create()

    @Provides
    @Singleton
    fun peopleApi(@SignedIn retrofit: Retrofit): PeopleApi = retrofit.create()

    @Provides
    @Singleton
    fun searchApi(@SignedIn retrofit: Retrofit): SearchApi = retrofit.create()

    @Provides
    @Singleton
    fun storyApi(@SignedIn retrofit: Retrofit): StoryApi = retrofit.create()

    @Provides
    @Singleton
    fun chatApi(@SignedIn retrofit: Retrofit): ChatApi = retrofit.create()

    @Provides
    @Singleton
    fun notificationApi(@SignedIn retrofit: Retrofit): NotificationApi = retrofit.create()

    @Provides
    @Singleton
    fun auriApi(@SignedIn retrofit: Retrofit): AuriApi = retrofit.create()

    @Provides
    @Singleton
    fun auriToolsApi(@SignedIn retrofit: Retrofit): AuriToolsApi = retrofit.create()

    @Provides
    @Singleton
    fun missionApi(@SignedIn retrofit: Retrofit): MissionApi = retrofit.create()

    @Provides
    @Singleton
    fun communityApi(@SignedIn retrofit: Retrofit): CommunityApi = retrofit.create()

    @Provides
    @Singleton
    fun opportunityApi(@SignedIn retrofit: Retrofit): OpportunityApi = retrofit.create()

    @Provides
    @Singleton
    fun settingsApi(@SignedIn retrofit: Retrofit): SettingsApi = retrofit.create()

    @Provides
    @Singleton
    fun twoFactorApi(@SignedIn retrofit: Retrofit): TwoFactorApi = retrofit.create()

    @Provides
    @Singleton
    fun preferencesApi(@SignedIn retrofit: Retrofit): PreferencesApi = retrofit.create()

    @Provides
    @Singleton
    fun screenTimeApi(@SignedIn retrofit: Retrofit): ScreenTimeApi = retrofit.create()

    @Provides
    @Singleton
    fun emailApi(@SignedIn retrofit: Retrofit): EmailApi = retrofit.create()

    @Provides
    @Singleton
    fun tagApi(@SignedIn retrofit: Retrofit): TagApi = retrofit.create()

    @Provides
    @Singleton
    fun moderationApi(@SignedIn retrofit: Retrofit): ModerationApi = retrofit.create()

    @Provides
    @Singleton
    fun liveApi(@SignedIn retrofit: Retrofit): LiveApi = retrofit.create()

    @Provides
    @Singleton
    fun callApi(@SignedIn retrofit: Retrofit): CallApi = retrofit.create()

    @Provides
    @Singleton
    fun onboardingApi(@SignedIn retrofit: Retrofit): OnboardingApi = retrofit.create()

    @Provides
    @Singleton
    fun postToolsApi(@SignedIn retrofit: Retrofit): PostToolsApi = retrofit.create()

    @Provides
    fun chatSocket(socket: OkHttpChatSocket): ChatSocket = socket

    @Provides
    @Singleton
    fun auriStream(stream: OkHttpAuriStream): AuriStream = stream

    @Provides
    @Singleton
    @MediaDownloads
    fun mediaClient(
        config: AppConfig,
        client: OkHttpClient,
        bearer: BearerInterceptor,
        refresh: RefreshAuthenticator,
    ): OkHttpClient = client.forMedia(config.baseUrl, bearer, refresh)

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
