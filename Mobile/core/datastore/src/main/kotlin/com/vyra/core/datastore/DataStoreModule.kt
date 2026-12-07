package com.vyra.core.datastore

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.vyra.core.common.TokenStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DataStoreModule {

    @Provides
    @Singleton
    fun tokenStore(@ApplicationContext context: Context, cipher: KeystoreTokenCipher): TokenStore =
        EncryptedTokenStore(context.store("session"), cipher)

    @Provides
    @Singleton
    fun appPreferences(@ApplicationContext context: Context): AppPreferences =
        AppPreferences(context.store("preferences"))

    private fun Context.store(name: String) = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { preferencesDataStoreFile(name) },
    )
}
