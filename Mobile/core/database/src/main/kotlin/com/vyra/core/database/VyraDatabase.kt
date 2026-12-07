package com.vyra.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** A cache of what the server sent. Each schema version is exported to `schemas/` for migration tests. */
@Database(entities = [AccountEntity::class], version = 1)
abstract class VyraDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
}

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): VyraDatabase =
        Room.databaseBuilder(context, VyraDatabase::class.java, "vyra.db").build()

    @Provides
    fun accountDao(database: VyraDatabase): AccountDao = database.accountDao()
}
