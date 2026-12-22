package com.vyra.core.data

import androidx.paging.Pager
import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.PostDao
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
    /** Goes up whenever the person follows, blocks or mutes someone or takes it back, because Home changes with it. */
    val followChanges: StateFlow<Int>

    suspend fun profile(username: String): Outcome<Profile>
    fun search(query: String): Flow<PagingData<User>>

    /** [username] is ignored for [PeopleList.REQUESTS] and the lists after it, which are always your own. */
    fun people(list: PeopleList, username: String): Flow<PagingData<User>>

    /** [people], with whether you follow each of them where the list says so: followers and following. */
    fun connections(list: PeopleList, username: String): Flow<PagingData<Connection>>

    /** Everyone in one of your own lists, all pages of it: for choosing who's in it. */
    suspend fun everyone(list: PeopleList): Outcome<List<User>>

    /** Takes someone out of your followers. They aren't told. */
    suspend fun removeFollower(username: String): Outcome<Unit>

    /** Following a private account only asks, so the answer may be [FollowStatus.PENDING]. */
    suspend fun setFollowing(username: String, follow: Boolean): Outcome<FollowStatus>
    suspend fun answerRequest(username: String, accept: Boolean): Outcome<Unit>

    /** Blocking also ends following, both ways, and removes their posts from the phone. They aren't told. */
    suspend fun block(username: String): Outcome<Unit>
    suspend fun unblock(username: String): Outcome<Unit>

    /** Keeps their posts and stories out of your feeds; their profile still shows everything. They aren't told. */
    suspend fun setMuted(username: String, mute: Boolean): Outcome<Unit>

    /**
     * Quietly limits someone: others see their new comments on your posts only once you approve them, and your
     * chat with them moves to requests, where it stays after taking it back. They aren't told.
     */
    suspend fun setRestricted(username: String, restrict: Boolean): Outcome<Unit>

    /** Close friends see what you share with close friends only. They aren't told when it's taken back. */
    suspend fun setCloseFriend(username: String, add: Boolean): Outcome<Unit>

    /** Hides your stories and highlights from someone, even a close friend. They aren't told. */
    suspend fun setStoryHidden(username: String, hide: Boolean): Outcome<Unit>
}

@Singleton
internal class DefaultPeopleRepository @Inject constructor(
    private val api: PeopleApi,
    private val caller: ApiCaller,
    private val posts: PostDao,
    private val chats: ChatRepository,
) : PeopleRepository {
    private val _followChanges = MutableStateFlow(0)
    override val followChanges: StateFlow<Int> = _followChanges.asStateFlow()

    override suspend fun profile(username: String) = caller.call { api.profile(username) }.map { it.toProfile() }

    override fun search(query: String): Flow<PagingData<User>> = Pager(pagingConfig) {
        ApiPagingSource(caller, first = { api.search(query) }, next = api::searchPage, map = UserDto::toUser)
    }.flow

    override fun people(list: PeopleList, username: String): Flow<PagingData<User>> =
        apiPager(caller, list.path(username), api::edges) { it.user.toUser() }

    override fun connections(list: PeopleList, username: String): Flow<PagingData<Connection>> =
        apiPager(caller, list.path(username), api::edges) { edge ->
            Connection(edge.user.toUser(), edge.followStatus?.let(FollowStatus::of))
        }

    override suspend fun everyone(list: PeopleList) = caller.call {
        val everyone = mutableListOf<User>()
        var path: String? = list.path(username = "")
        while (path != null) {
            val page = api.edges(path)
            page.results.mapTo(everyone) { it.user.toUser() }
            path = page.nextPath
        }
        everyone.toList()
    }

    override suspend fun removeFollower(username: String) = caller.call { api.removeFollower(username) }.map {
        _followChanges.update { count -> count + 1 }
    }

    private fun PeopleList.path(username: String) = when (this) {
        PeopleList.FOLLOWERS -> Paths.followers(username)
        PeopleList.FOLLOWING -> Paths.following(username)
        PeopleList.REQUESTS -> Paths.FOLLOW_REQUESTS
        PeopleList.BLOCKED -> Paths.BLOCKED
        PeopleList.RESTRICTED -> Paths.RESTRICTED
        PeopleList.MUTED -> Paths.MUTED
        PeopleList.CLOSE_FRIENDS -> Paths.CLOSE_FRIENDS
        PeopleList.STORY_HIDDEN -> Paths.STORY_HIDDEN
    }

    override suspend fun setFollowing(username: String, follow: Boolean) =
        caller.call { if (follow) api.follow(username) else api.unfollow(username) }.map {
            _followChanges.update { count -> count + 1 }
            FollowStatus.of(it.followStatus)
        }

    override suspend fun answerRequest(username: String, accept: Boolean) =
        caller.call { if (accept) api.acceptRequest(username) else api.rejectRequest(username) }

    override suspend fun block(username: String): Outcome<Unit> = caller.call {
        // The id first: posts on the phone are found by it, because usernames can change.
        val id = api.profile(username).id
        api.block(username)
        id
    }.map {
        posts.deleteByAuthor(it)
        _followChanges.update { count -> count + 1 }
    }

    override suspend fun unblock(username: String) = caller.call { api.unblock(username) }.map {
        _followChanges.update { count -> count + 1 }
    }

    override suspend fun setMuted(username: String, mute: Boolean): Outcome<Unit> = caller.call {
        if (mute) {
            val id = api.profile(username).id
            api.mute(username)
            id
        } else {
            api.unmute(username)
            null
        }
    }.map { mutedId ->
        // Reels and Explore don't load again by themselves, as Home and the stories do.
        if (mutedId != null) posts.takeOutOfFeeds(mutedId)
        _followChanges.update { count -> count + 1 }
    }

    override suspend fun setRestricted(username: String, restrict: Boolean) =
        caller.call { if (restrict) api.restrict(username) else api.unrestrict(username) }.map {
            if (restrict) {
                // The chat has moved on the server. Offline, the lists catch up with the next connection.
                chats.refresh(ChatBox.INBOX)
                chats.refresh(ChatBox.REQUESTS)
            }
        }

    override suspend fun setCloseFriend(username: String, add: Boolean) =
        caller.call { if (add) api.addCloseFriend(username) else api.removeCloseFriend(username) }

    override suspend fun setStoryHidden(username: String, hide: Boolean) =
        caller.call { if (hide) api.hideStory(username) else api.unhideStory(username) }
}
