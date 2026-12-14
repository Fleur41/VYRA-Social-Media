package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import com.vyra.core.network.SoundChangeDto
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Reel sounds: who made them, the reels that use them, and the creator's choices about them. */
interface SoundRepository {
    suspend fun sound(id: String): Outcome<Sound>

    /** Reels the person may see that use the sound, newest first. */
    fun reels(id: String): Flow<PagingData<Post>>

    /** For the creator: whether others may use the sound, and download it. Unchanged when null. */
    suspend fun change(id: String, allowReuse: Boolean? = null, allowDownload: Boolean? = null): Outcome<Sound>
}

@Singleton
internal class DefaultSoundRepository @Inject constructor(
    private val api: PostApi,
    private val caller: ApiCaller,
) : SoundRepository {
    override suspend fun sound(id: String) = caller.call { api.sound(id) }.map { it.toSound() }

    override fun reels(id: String) = apiPager(caller, Paths.soundReels(id), api::posts) { it.toPost() }

    override suspend fun change(id: String, allowReuse: Boolean?, allowDownload: Boolean?) =
        caller.call { api.changeSound(id, SoundChangeDto(allowReuse, allowDownload)) }.map { it.toSound() }
}
