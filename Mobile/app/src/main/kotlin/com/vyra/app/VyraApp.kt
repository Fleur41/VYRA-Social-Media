package com.vyra.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppLanguage
import com.vyra.core.data.MediaCache
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

@HiltAndroidApp
class VyraApp : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var media: Lazy<MediaCache>

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.wrap(base))

    override fun newImageLoader(context: PlatformContext): ImageLoader = media.get().newImageLoader()
}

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
