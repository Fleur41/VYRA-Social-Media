package com.vyra.feature.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.Profile
import com.vyra.core.data.ProfileGrid
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class UserRoute(val username: String)

data class ProfileState(
    val profile: Profile? = null,
    val refreshing: Boolean = false,
    /** While following them, or something from the ⋮ menu, is waiting for the server. */
    val changing: Boolean = false,
    val error: AppError? = null,
)

/** Your own profile. It comes from the cache, so it also shows offline. */
@HiltViewModel
class OwnProfileViewModel @Inject constructor(
    private val accounts: AccountRepository,
    posts: PostRepository,
) : ViewModel() {
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<AppError?>(null)

    val state = combine(accounts.account.map { it?.toProfile() }, refreshing, error) { profile, refreshing, error ->
        ProfileState(profile, refreshing, error = error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileState())

    private val username = accounts.account.filterNotNull().map { it.username }.distinctUntilChanged()

    /** Each tab's list; one starts loading when its tab is first shown. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val grids: Map<ProfileGrid, Flow<PagingData<Post>>> = ProfileGrid.entries.associateWith { grid ->
        username.flatMapLatest { posts.postsOf(it, grid) }.cachedIn(viewModelScope)
    }

    fun refresh() {
        if (!refreshing.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            error.value = (accounts.refresh() as? Outcome.Failure)?.error
            refreshing.value = false
        }
    }
}

/** Anyone's profile, always as the server allows it right now. */
@HiltViewModel
class UserProfileViewModel(
    private val username: String,
    private val people: PeopleRepository,
    posts: PostRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, people: PeopleRepository, posts: PostRepository) :
        this(handle.toRoute<UserRoute>().username, people, posts)

    private val _state = MutableStateFlow(ProfileState())
    val state: StateFlow<ProfileState> = _state.asStateFlow()

    private val canView = _state.map { it.profile?.canViewContent == true }.distinctUntilChanged()

    /** Each tab's list: empty until the server says the posts may be seen, and again if that changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val grids: Map<ProfileGrid, Flow<PagingData<Post>>> = ProfileGrid.entries.associateWith { grid ->
        canView.flatMapLatest { if (it) posts.postsOf(username, grid) else flowOf(PagingData.empty()) }
            .cachedIn(viewModelScope)
    }

    fun refresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch { load() }
    }

    fun setFollowing(follow: Boolean) = change({ people.setFollowing(username, follow) }) { profile, status ->
        profile.copy(followStatus = status)
    }

    /** Their posts disappear at once; loading again fills in the rest. */
    fun setBlocked(block: Boolean) = change({ if (block) people.block(username) else people.unblock(username) }) { profile, _ ->
        profile.copy(isBlocked = block, canViewContent = profile.canViewContent && !block)
    }

    fun setMuted(mute: Boolean) = change({ people.setMuted(username, mute) }) { profile, _ -> profile.copy(isMuted = mute) }

    fun setRestricted(restrict: Boolean) = change({ people.setRestricted(username, restrict) }) { profile, _ ->
        profile.copy(isRestricted = restrict)
    }

    fun setCloseFriend(add: Boolean) = change({ people.setCloseFriend(username, add) }) { profile, _ ->
        profile.copy(isCloseFriend = add)
    }

    fun setStoryHidden(hide: Boolean) = change({ people.setStoryHidden(username, hide) }) { profile, _ ->
        profile.copy(isStoryHidden = hide)
    }

    private fun <T> change(request: suspend () -> Outcome<T>, show: (Profile, T) -> Profile) {
        if (_state.value.changing) return
        _state.update { it.copy(changing = true, error = null) }
        viewModelScope.launch {
            when (val result = request()) {
                is Outcome.Success -> {
                    _state.update { it.copy(profile = it.profile?.let { profile -> show(profile, result.data) }) }
                    // The counts and what may be seen change with it.
                    load()
                }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
            _state.update { it.copy(changing = false) }
        }
    }

    private suspend fun load() {
        val result = people.profile(username)
        _state.update {
            when (result) {
                is Outcome.Success -> it.copy(profile = result.data, refreshing = false, error = null)
                is Outcome.Failure -> {
                    // Blocked or deleted since: don't keep showing the old copy.
                    val gone = (result.error as? AppError.Api)?.status == 404
                    it.copy(profile = if (gone) null else it.profile, refreshing = false, error = result.error)
                }
            }
        }
    }
}

private fun Account.toProfile() = Profile(
    user = User(id, username, displayName, avatarUrl, isVerified),
    bio = bio,
    website = website,
    location = location,
    isPrivate = isPrivate,
    postsCount = postsCount,
    followersCount = followersCount,
    followingCount = followingCount,
    followStatus = null,
    followsYou = false,
    isBlocked = false,
    canViewContent = true,
)

internal val ProfileState.notFound get() = profile == null && (error as? AppError.Api)?.status == 404

internal val Profile.isFollowing get() = followStatus == FollowStatus.FOLLOWING
