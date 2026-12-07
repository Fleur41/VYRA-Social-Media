package com.vyra.app

import android.app.Application
import com.vyra.core.common.AppConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent

@HiltAndroidApp
class VyraApp : Application()

@Module
@InstallIn(SingletonComponent::class)
internal object ConfigModule {
    @Provides
    fun config() = AppConfig(
        baseUrl = BuildConfig.BASE_URL,
        versionName = BuildConfig.VERSION_NAME,
        googleClientId = BuildConfig.GOOGLE_CLIENT_ID,
        logNetwork = BuildConfig.DEBUG,
    )
}
