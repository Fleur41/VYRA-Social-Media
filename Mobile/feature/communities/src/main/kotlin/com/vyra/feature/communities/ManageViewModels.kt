package com.vyra.feature.communities

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.BannedMember
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityChanges
import com.vyra.core.data.CommunityMember
import com.vyra.core.data.CommunityPost
import com.vyra.core.data.CommunityRepository
import com.vyra.core.data.CommunityRole
import com.vyra.core.data.MAX_TOPICS
import com.vyra.core.data.ModLogEntry
import com.vyra.core.data.topicsOf
import com.vyra.core.data.topicsText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data class ManageCommunityRoute(val slug: String)

@Serializable
data class EditCommunityRoute(val slug: String)

/** With [handOver], the owner chooses who gets the community. */
@Serializable
data class CommunityMembersRoute(val slug: String, val handOver: Boolean = false)

@Serializable
data class BannedMembersRoute(val slug: String)

@Serializable
data class RemovedPostsRoute(val slug: String)

@Serializable
data class CommunityLogRoute(val slug: String)

data class ManageCommunityState(
    val community: Community? = null,
    val loadError: AppError? = null,
    val deleting: Boolean = false,
    val deleted: Boolean = false,
    /** Something that didn't work, shown once. */
    val error: AppError? = null,
)

@HiltViewModel
class ManageCommunityViewModel(val slug: String, private val communities: CommunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) :
        this(handle.toRoute<ManageCommunityRoute>().slug, communities)

    private val _state = MutableStateFlow(ManageCommunityState())
    val state: StateFlow<ManageCommunityState> = _state.asStateFlow()

    /** Each time the screen shows: the name, the role or the owner may have changed further in. */
    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = communities.community(slug)) {
                is Outcome.Success -> _state.update { it.copy(community = result.data) }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun delete() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            when (val result = communities.delete(slug)) {
                is Outcome.Success -> _state.update { it.copy(deleting = false, deleted = true) }
                is Outcome.Failure -> _state.update { it.copy(deleting = false, error = result.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

data class EditCommunityState(
    /** As it was when the form opened. */
    val community: Community? = null,
    val loadError: AppError? = null,
    val name: String = "",
    val description: String = "",
    val rules: String = "",
    val topics: String = "",
    val isPrivate: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: AppError? = null,
) {
    /** Only what's different, or `null`. */
    val changes: CommunityChanges?
        get() {
            val before = community ?: return null
            return CommunityChanges(
                name = name.trim().takeIf { it != before.name },
                description = description.trim().takeIf { it != before.description },
                rules = rules.trim().takeIf { it != before.rules },
                topics = topicsOf(topics).takeIf { it != before.topics },
                isPrivate = isPrivate.takeIf { it != before.isPrivate },
            ).takeIf { it != CommunityChanges() }
        }
    val canSave get() = !saving && name.isNotBlank() && topicsOf(topics).size <= MAX_TOPICS && changes != null

    /** Saving lets in everyone who's waiting and shows the posts to anyone. */
    val opensUp get() = community?.isPrivate == true && !isPrivate
}

@HiltViewModel
class EditCommunityViewModel(private val slug: String, private val communities: CommunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) :
        this(handle.toRoute<EditCommunityRoute>().slug, communities)

    private val _state = MutableStateFlow(EditCommunityState())
    val state: StateFlow<EditCommunityState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = communities.community(slug)) {
                is Outcome.Success -> result.data.let { community ->
                    _state.value = EditCommunityState(
                        community = community,
                        name = community.name,
                        description = community.description,
                        rules = community.rules,
                        topics = community.topics.joinToString(", "),
                        isPrivate = community.isPrivate,
                    )
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun onName(value: String) = _state.update { it.copy(name = value.take(MAX_NAME), error = null) }
    fun onDescription(value: String) = _state.update { it.copy(description = value.take(MAX_DESCRIPTION), error = null) }
    fun onRules(value: String) = _state.update { it.copy(rules = value.take(MAX_RULES), error = null) }
    fun onTopics(value: String) = _state.update { it.copy(topics = topicsText(value), error = null) }
    fun onPrivate(value: Boolean) = _state.update { it.copy(isPrivate = value, error = null) }

    fun save() {
        val form = _state.value
        val changes = form.changes
        if (!form.canSave || changes == null) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            when (val result = communities.update(slug, changes)) {
                is Outcome.Success -> _state.update { it.copy(saving = false, saved = true) }
                is Outcome.Failure -> _state.update { it.copy(saving = false, error = result.error) }
            }
        }
    }
}

data class CommunityMembersState(
    /** Says what the viewer may do here. */
    val community: Community? = null,
    val query: String = "",
    /** Only those who run it. */
    val team: Boolean = false,
    /** Roles given here, by username: the list itself only changes when it's loaded again. */
    val roles: Map<String, CommunityRole> = emptyMap(),
    /** Removed or banned here. */
    val gone: Set<String> = emptySet(),
    /** Usernames being changed. */
    val busy: Set<String> = emptySet(),
    val handedOver: Boolean = false,
    /** Something that didn't work, shown once. */
    val error: AppError? = null,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class CommunityMembersViewModel(
    private val slug: String,
    val handOver: Boolean,
    private val communities: CommunityRepository,
    private val accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository, accounts: AccountRepository) :
        this(handle.toRoute<CommunityMembersRoute>().slug, handle.toRoute<CommunityMembersRoute>().handOver, communities, accounts)

    private val _state = MutableStateFlow(CommunityMembersState())
    val state: StateFlow<CommunityMembersState> = _state.asStateFlow()

    /** Searches once typing pauses. */
    val members: Flow<PagingData<CommunityMember>> = _state.map { it.query.trim() to it.team }.distinctUntilChanged()
        .debounce { (query, _) -> if (query.isEmpty()) 0L else 300L }
        .flatMapLatest { (query, team) -> communities.members(slug, query, team) }
        .cachedIn(viewModelScope)

    init {
        loadCommunity()
    }

    private fun loadCommunity() {
        viewModelScope.launch {
            when (val result = communities.community(slug)) {
                is Outcome.Success -> _state.update { it.copy(community = result.data) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun onQuery(value: String) = _state.update { it.copy(query = value.take(50)) }

    fun onTeam(value: Boolean) = _state.update { it.copy(team = value) }

    fun setRole(member: CommunityMember, role: CommunityRole) = change(member, { communities.setRole(slug, it, role) }) {
        copy(roles = roles + (member.user.username to role))
    }

    fun remove(member: CommunityMember, ban: Boolean, reason: String) =
        change(member, { communities.removeMember(slug, it, ban, reason) }) { copy(gone = gone + member.user.username) }

    /** The person who hands it over becomes an admin; their own row shows that too. */
    fun transfer(member: CommunityMember) {
        viewModelScope.launch {
            val me = accounts.account.first()?.username
            change(member, { communities.transfer(slug, it) }) { community ->
                copy(
                    community = community,
                    roles = roles + (member.user.username to CommunityRole.OWNER) + listOfNotNull(me?.let { it to CommunityRole.ADMIN }),
                    handedOver = true,
                )
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun <T> change(
        member: CommunityMember,
        block: suspend (String) -> Outcome<T>,
        done: CommunityMembersState.(T) -> CommunityMembersState,
    ) {
        val username = member.user.username
        if (username in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + username, error = null) }
        viewModelScope.launch {
            val result = block(username)
            _state.update {
                val state = it.copy(busy = it.busy - username)
                when (result) {
                    is Outcome.Success -> state.done(result.data)
                    is Outcome.Failure -> state.copy(error = result.error)
                }
            }
        }
    }
}

data class RemovedPostsState(val restored: Set<String> = emptySet(), val error: AppError? = null)

@HiltViewModel
class RemovedPostsViewModel(slug: String, private val communities: CommunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) :
        this(handle.toRoute<RemovedPostsRoute>().slug, communities)

    val posts: Flow<PagingData<CommunityPost>> = communities.removedPosts(slug).cachedIn(viewModelScope)

    private val _state = MutableStateFlow(RemovedPostsState())
    val state: StateFlow<RemovedPostsState> = _state.asStateFlow()

    fun restore(id: String) {
        if (id in _state.value.restored) return
        _state.update { it.copy(restored = it.restored + id, error = null) }
        viewModelScope.launch {
            (communities.restorePost(id) as? Outcome.Failure)?.let { failed ->
                _state.update { it.copy(restored = it.restored - id, error = failed.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

data class BannedMembersState(val lifted: Set<String> = emptySet(), val error: AppError? = null)

@HiltViewModel
class BannedMembersViewModel(private val slug: String, private val communities: CommunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) :
        this(handle.toRoute<BannedMembersRoute>().slug, communities)

    val banned: Flow<PagingData<BannedMember>> = communities.banned(slug).cachedIn(viewModelScope)

    private val _state = MutableStateFlow(BannedMembersState())
    val state: StateFlow<BannedMembersState> = _state.asStateFlow()

    fun unban(username: String) {
        if (username in _state.value.lifted) return
        _state.update { it.copy(lifted = it.lifted + username, error = null) }
        viewModelScope.launch {
            (communities.unban(slug, username) as? Outcome.Failure)?.let { failed ->
                _state.update { it.copy(lifted = it.lifted - username, error = failed.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

@HiltViewModel
class CommunityLogViewModel @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) : ViewModel() {
    val entries: Flow<PagingData<ModLogEntry>> =
        communities.log(handle.toRoute<CommunityLogRoute>().slug).cachedIn(viewModelScope)
}
