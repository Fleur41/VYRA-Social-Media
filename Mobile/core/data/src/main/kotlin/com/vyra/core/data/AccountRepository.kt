package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.network.AccountApi
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.MeDto
import com.vyra.core.network.UpdateMeDto
import com.vyra.core.network.avatarUpload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Changes to your own profile. `null` leaves a field as it is. */
data class ProfileChanges(
    val username: String? = null,
    val displayName: String? = null,
    val bio: String? = null,
    val website: String? = null,
    val location: String? = null,
    val isPrivate: Boolean? = null,
)

interface AccountRepository {
    /** The cached profile; updates after every call below. */
    val account: Flow<Account?>

    suspend fun refresh(): Outcome<Unit>
    suspend fun update(changes: ProfileChanges): Outcome<Unit>
    suspend fun setPhoto(jpeg: ByteArray): Outcome<Unit>
    suspend fun removePhoto(): Outcome<Unit>
}

internal class DefaultAccountRepository @Inject constructor(
    private val api: AccountApi,
    private val caller: ApiCaller,
    private val dao: AccountDao,
) : AccountRepository {

    override val account = dao.observe().map { it?.toAccount() }

    override suspend fun refresh() = saving { api.me() }

    override suspend fun update(changes: ProfileChanges) = saving {
        api.update(
            UpdateMeDto(
                username = changes.username,
                displayName = changes.displayName,
                bio = changes.bio,
                website = changes.website,
                location = changes.location,
                isPrivate = changes.isPrivate,
            ),
        )
    }

    override suspend fun setPhoto(jpeg: ByteArray) = saving { api.setAvatar(avatarUpload(jpeg)) }

    override suspend fun removePhoto() = saving {
        api.removeAvatar()
        api.me()
    }

    private suspend fun saving(request: suspend () -> MeDto): Outcome<Unit> =
        caller.call(request).map { dao.replace(it.toEntity()) }
}
