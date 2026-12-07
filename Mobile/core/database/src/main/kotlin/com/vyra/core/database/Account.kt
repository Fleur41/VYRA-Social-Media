package com.vyra.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** The signed-in person's own profile, kept so it shows straight away and offline. */
@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey val id: String,
    val username: String,
    val email: String,
    val emailVerified: Boolean,
    val displayName: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val bio: String,
    val website: String,
    val location: String,
    val isPrivate: Boolean,
    val postsCount: Int,
    val followersCount: Int,
    val followingCount: Int,
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM account LIMIT 1")
    fun observe(): Flow<AccountEntity?>

    @Insert
    suspend fun insert(account: AccountEntity)

    @Query("DELETE FROM account")
    suspend fun clear()

    /** There is only ever one account on the device. */
    @Transaction
    suspend fun replace(account: AccountEntity) {
        clear()
        insert(account)
    }
}
