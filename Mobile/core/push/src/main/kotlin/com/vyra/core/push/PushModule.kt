package com.vyra.core.push

import com.vyra.core.data.NotificationTray
import com.vyra.core.data.PushTokens
import com.vyra.core.data.UploadScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface PushModule {
    @Binds fun tokens(tokens: FirebasePushTokens): PushTokens

    @Binds fun tray(tray: AndroidNotificationTray): NotificationTray

    @Binds fun uploads(scheduler: WorkUploadScheduler): UploadScheduler
}
