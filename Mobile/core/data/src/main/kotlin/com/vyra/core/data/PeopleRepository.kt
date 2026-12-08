package com.vyra.core.data

import androidx.paging.Pager
import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.Paths
import com.vyra.core.network.PeopleApi
import com.vyra.core.network.UserDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

interface PeopleRepository {
    /** Goes up whenever the person follows or unfollows someone, because Home changes with it. */
    val followChanges: StateFlow<Int>

    suspend fun profile(username: String): Outcome<Profile>
    fun search(query: String): Flow<PagingData<User>>

    /** [username] is ignored for [PeopleList.REQUESTS], which are always your own. */
    fun people(list: PeopleList, username: String): Flow<PagingData<User>>

    /** Following a private account only asks, so the answer may be [FollowStatus.PENDING]. */
    suspend fun setFollowing(username: String, follow: Boolean): Outcome<FollowStatus>
    suspend fun answerRequest(username: String, accept: Boolean): Outcome<Unit>
}

@Singleton
internal class DefaultPeopleRepository @Inject constructor(
    private val api: PeopleApi,
    private val caller: ApiCaller,
) : PeopleRepository {
    private val _followChanges = MutableStateFlow(0)
    override val followChanges: StateFlow<Int> = _followChanges.asStateFlow()

    override suspend fun profile(username: String) = caller.call { api.profile(username) }.map { it.toProfile() }

    override fun search(query: String): Flow<PagingData<User>> = Pager(pagingConfig) {
        ApiPagingSource(caller, first = { api.search(query) }, next = api::searchPage, map = UserDto::toUser)
    }.flow

    override fun people(list: PeopleList, username: String): Flow<PagingData<User>> {
        val path = when (list) {
            PeopleList.FOLLOWERS -> Paths.followers(username)
            PeopleList.FOLLOWING -> Paths.following(username)
            PeopleList.REQUESTS -> Paths.FOLLOW_REQUESTS
        }
        return apiPager(caller, path, api::edges) { it.user.toUser() }
    }

    override suspend fun setFollowing(username: String, follow: Boolean) =
        caller.call { if (follow) api.follow(username) else api.unfollow(username) }.map {
            _followChanges.update { count -> count + 1 }
            FollowStatus.of(it.followStatus)
        }

    override suspend fun answerRequest(username: String, accept: Boolean) =
        caller.call { if (accept) api.acceptRequest(username) else api.rejectRequest(username) }
}
