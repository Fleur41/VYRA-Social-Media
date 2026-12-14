package com.vyra.core.database

import android.content.Context
import androidx.room.AutoMigration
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
@Database(
    entities = [AccountEntity::class, PostEntity::class, PostListEntry::class, PostListState::class],
    version = 4,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class VyraDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun postDao(): PostDao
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

    @Provides
    fun postDao(database: VyraDatabase): PostDao = database.postDao()
}
