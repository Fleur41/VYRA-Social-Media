package com.vyra.feature.communities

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
import com.vyra.core.data.Community
import com.vyra.core.data.CommunityComment
import com.vyra.core.data.CommunityPost
import com.vyra.core.data.CommunityRepository
import com.vyra.core.data.JoinRequest
import com.vyra.core.data.NewCommunity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object CommunitiesRoute

@Serializable
data object NewCommunityRoute

@Serializable
data class CommunityRoute(val slug: String)

@Serializable
data class CommunityPostRoute(val id: String)

@Serializable
data class JoinRequestsRoute(val slug: String)

/** The most a post or comment can hold, as on the server. */
internal const val MAX_POST = 4000
internal const val MAX_COMMENT = 1000
internal const val MAX_NAME = 60
internal const val MAX_DESCRIPTION = 500
internal const val MAX_RULES = 2000
internal const val MAX_TOPICS = 5

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class CommunitiesViewModel @Inject constructor(private val communities: CommunityRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val version = MutableStateFlow(0)

    /** Searches once typing pauses, and again once a community was edited or deleted here. */
    val discover: Flow<PagingData<Community>> = _query.map(String::trim).debounce(300).distinctUntilChanged()
        .combine(communities.changes) { query, _ -> query }
        .flatMapLatest { communities.discover(it) }
        .cachedIn(viewModelScope)

    val mine: Flow<PagingData<Community>> = version.flatMapLatest { communities.mine() }.cachedIn(viewModelScope)

    fun onQuery(value: String) {
        _query.value = value.take(100)
    }

    /** After joining or leaving one, coming back. */
    fun refreshMine() = version.update { it + 1 }

    /** Communities joined from the list, by address: the list itself only changes when it's loaded again. */
    private val _joined = MutableStateFlow<Map<String, Community>>(emptyMap())
    val joined: StateFlow<Map<String, Community>> = _joined.asStateFlow()

    /** Addresses being joined, so their buttons wait. */
    private val _joining = MutableStateFlow<Set<String>>(emptySet())
    val joining: StateFlow<Set<String>> = _joining.asStateFlow()

    private val _error = MutableStateFlow<AppError?>(null)
    /** Something that didn't work, shown once. */
    val error: StateFlow<AppError?> = _error.asStateFlow()

    /** Instagram's Follow button, for a community: a private one gets a request instead. */
    fun join(slug: String) {
        if (slug in _joining.value) return
        _joining.update { it + slug }
        viewModelScope.launch {
            when (val result = communities.join(slug)) {
                is Outcome.Success -> {
                    _joined.update { it + (slug to result.data) }
                    refreshMine()
                }
                is Outcome.Failure -> _error.value = result.error
            }
            _joining.update { it - slug }
        }
    }

    fun errorShown() {
        _error.value = null
    }
}

data class NewCommunityState(
    val name: String = "",
    val slug: String = "",
    /** Until the address is typed in, it follows the name. */
    val slugEdited: Boolean = false,
    val description: String = "",
    val rules: String = "",
    val topics: String = "",
    val isPrivate: Boolean = false,
    val saving: Boolean = false,
    val error: AppError? = null,
    val created: String? = null,
) {
    val canSave get() = !saving && name.isNotBlank() && SLUG.matches(slug) && topicsOf(topics).size <= MAX_TOPICS
}

private val SLUG = Regex("^[a-z0-9](?:[a-z0-9-]{1,48}[a-z0-9])$")

/** "Nairobi Night Runners!" becomes "nairobi-night-runners". */
internal fun slugOf(name: String): String =
    name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(50).trimEnd('-')

/** "Photography, #Travel" is two topics. */
internal fun topicsOf(text: String): List<String> =
    text.lowercase().split(',', '#', ' ', '\n').map { it.trimStart('-', '_').take(30) }.filter { it.isNotEmpty() }.distinct()

/** Only what a topic can hold, and what goes between two. */
internal fun topicsText(value: String): String =
    value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it in "-_#, " }.take(200)

@HiltViewModel
class NewCommunityViewModel @Inject constructor(private val communities: CommunityRepository) : ViewModel() {
    private val _state = MutableStateFlow(NewCommunityState())
    val state: StateFlow<NewCommunityState> = _state.asStateFlow()

    fun onName(value: String) = _state.update {
        val name = value.take(MAX_NAME)
        it.copy(name = name, slug = if (it.slugEdited) it.slug else slugOf(name), error = null)
    }

    fun onSlug(value: String) = _state.update {
        it.copy(slug = value.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' }.take(50), slugEdited = true, error = null)
    }

    fun onDescription(value: String) = _state.update { it.copy(description = value.take(MAX_DESCRIPTION), error = null) }

    fun onRules(value: String) = _state.update { it.copy(rules = value.take(MAX_RULES), error = null) }

    fun onTopics(value: String) = _state.update { it.copy(topics = topicsText(value), error = null) }

    fun onPrivate(value: Boolean) = _state.update { it.copy(isPrivate = value) }

    fun save() {
        val form = _state.value
        if (!form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = communities.create(
                NewCommunity(form.slug, form.name, form.description, form.rules, topicsOf(form.topics), form.isPrivate),
            )
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(saving = false, created = result.data.slug)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }
}

data class NewPostState(
    val body: String = "",
    val link: String = "",
    val sending: Boolean = false,
    val error: AppError? = null,
) {
    val canSend get() = !sending && body.isNotBlank()
}

/** The author's own post being changed. */
data class PostEdit(val post: CommunityPost, val form: NewPostState) {
    val canSave get() = form.canSend && (form.body.trim() != post.body || form.link != post.link.orEmpty())
}

/** Editing a post, the same on a community's page and on the post's own. */
class PostEditor(
    private val communities: CommunityRepository,
    private val scope: CoroutineScope,
    private val onSaved: (CommunityPost) -> Unit,
) {
    private val _edit = MutableStateFlow<PostEdit?>(null)
    val edit: StateFlow<PostEdit?> = _edit.asStateFlow()

    fun start(post: CommunityPost) {
        _edit.value = PostEdit(post, NewPostState(post.body, post.link.orEmpty()))
    }

    fun onBody(value: String) = change { it.copy(body = value.take(MAX_POST), error = null) }

    fun onLink(value: String) = change { it.copy(link = value.trim().take(500), error = null) }

    fun close() {
        if (_edit.value?.form?.sending != true) _edit.value = null
    }

    fun save() {
        val edit = _edit.value ?: return
        if (!edit.canSave) return
        change { it.copy(sending = true, error = null) }
        scope.launch {
            when (val result = communities.editPost(edit.post.id, edit.form.body, edit.form.link)) {
                is Outcome.Success -> {
                    _edit.value = null
                    onSaved(result.data)
                }
                is Outcome.Failure -> change { it.copy(sending = false, error = result.error) }
            }
        }
    }

    private fun change(block: (NewPostState) -> NewPostState) = _edit.update { it?.copy(form = block(it.form)) }
}

data class CommunityState(
    val community: Community? = null,
    val loadError: AppError? = null,
    val pinned: List<CommunityPost> = emptyList(),
    /** Joining or leaving. */
    val busy: Boolean = false,
    /** Something that didn't work, shown once. */
    val error: AppError? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CommunityViewModel(
    val slug: String,
    private val communities: CommunityRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository, accounts: AccountRepository) :
        this(handle.toRoute<CommunityRoute>().slug, communities, accounts)

    private val _state = MutableStateFlow(CommunityState())
    val state: StateFlow<CommunityState> = _state.asStateFlow()

    val editor = PostEditor(communities, viewModelScope) { reloadPosts() }

    private val _newPost = MutableStateFlow(NewPostState())
    val newPost: StateFlow<NewPostState> = _newPost.asStateFlow()

    val me: StateFlow<String?> = accounts.account.map { it?.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** For the photo next to "Write something…". */
    val account: StateFlow<Account?> = accounts.account
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val version = MutableStateFlow(0)
    val posts: Flow<PagingData<CommunityPost>> = version.flatMapLatest { communities.posts(slug) }.cachedIn(viewModelScope)

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val result = communities.community(slug)) {
                is Outcome.Success -> {
                    _state.update { it.copy(community = result.data) }
                    loadPinned(result.data)
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = result.error) }
            }
        }
    }

    fun join() = membership { communities.join(slug) }

    fun leave() = membership { communities.leave(slug) }

    fun onBody(value: String) = _newPost.update { it.copy(body = value.take(MAX_POST), error = null) }

    fun onLink(value: String) = _newPost.update { it.copy(link = value.trim().take(500), error = null) }

    /** Returns through [newPost]: once sent, it's empty again. */
    fun publish(onDone: () -> Unit) {
        val form = _newPost.value
        if (!form.canSend) return
        _newPost.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            when (val result = communities.newPost(slug, form.body, form.link)) {
                is Outcome.Success -> {
                    _newPost.value = NewPostState()
                    reloadPosts()
                    onDone()
                }
                is Outcome.Failure -> _newPost.update { it.copy(sending = false, error = result.error) }
            }
        }
    }

    fun delete(post: CommunityPost) = act { communities.deletePost(post.id) }

    fun remove(post: CommunityPost, reason: String) = act { communities.removePost(post.id, reason) }

    fun setPinned(post: CommunityPost, pinned: Boolean) = act { communities.setPinned(post.id, pinned) }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun reloadPosts() {
        version.update { it + 1 }
        _state.value.community?.let { viewModelScope.launch { loadPinned(it) } }
    }

    private suspend fun loadPinned(community: Community) {
        if (!community.canRead) return _state.update { it.copy(pinned = emptyList()) }
        (communities.pinned(slug) as? Outcome.Success)?.let { pinned -> _state.update { it.copy(pinned = pinned.data) } }
    }

    private fun membership(block: suspend () -> Outcome<Community>) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            when (val result = block()) {
                is Outcome.Success -> {
                    val before = _state.value.community
                    _state.update { it.copy(busy = false, community = result.data) }
                    // Joining a private community shows its posts; leaving one hides them.
                    if (before?.canRead != result.data.canRead) reloadPosts()
                }
                is Outcome.Failure -> _state.update { it.copy(busy = false, error = result.error) }
            }
        }
    }

    private fun act(block: suspend () -> Outcome<*>) {
        viewModelScope.launch {
            when (val result = block()) {
                is Outcome.Success -> reloadPosts()
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }
}

data class CommunityPostState(
    val post: CommunityPost? = null,
    val community: Community? = null,
    val loadError: AppError? = null,
    val comment: String = "",
    val sending: Boolean = false,
    val error: AppError? = null,
    /** Deleted or removed: the screen closes. */
    val gone: Boolean = false,
) {
    val canSend get() = !sending && comment.isNotBlank() && community?.isMember == true
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CommunityPostViewModel(
    private val id: String,
    private val communities: CommunityRepository,
    accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository, accounts: AccountRepository) :
        this(handle.toRoute<CommunityPostRoute>().id, communities, accounts)

    private val _state = MutableStateFlow(CommunityPostState())
    val state: StateFlow<CommunityPostState> = _state.asStateFlow()

    val editor = PostEditor(communities, viewModelScope) { saved -> _state.update { it.copy(post = saved) } }

    val me: StateFlow<String?> = accounts.account.map { it?.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val version = MutableStateFlow(0)
    val comments: Flow<PagingData<CommunityComment>> =
        version.flatMapLatest { communities.comments(id) }.cachedIn(viewModelScope)

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loadError = null) }
        viewModelScope.launch {
            when (val post = communities.post(id)) {
                is Outcome.Success -> {
                    _state.update { it.copy(post = post.data) }
                    // Who may comment and moderate.
                    (communities.community(post.data.communitySlug) as? Outcome.Success)?.let { community ->
                        _state.update { it.copy(community = community.data) }
                    }
                }
                is Outcome.Failure -> _state.update { it.copy(loadError = post.error) }
            }
        }
    }

    fun onComment(value: String) = _state.update { it.copy(comment = value.take(MAX_COMMENT), error = null) }

    fun send() {
        val form = _state.value
        if (!form.canSend) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            when (val result = communities.comment(id, form.comment)) {
                is Outcome.Success -> {
                    _state.update { state ->
                        state.copy(comment = "", sending = false, post = state.post?.let { it.copy(commentCount = it.commentCount + 1) })
                    }
                    version.update { it + 1 }
                }
                is Outcome.Failure -> _state.update { it.copy(sending = false, error = result.error) }
            }
        }
    }

    fun delete(comment: CommunityComment) = commentGone { communities.deleteComment(comment.id) }

    fun remove(comment: CommunityComment, reason: String) = commentGone { communities.removeComment(comment.id, reason) }

    fun deletePost() = postGone { communities.deletePost(id) }

    fun removePost(reason: String) = postGone { communities.removePost(id, reason) }

    fun setPinned(pinned: Boolean) {
        viewModelScope.launch {
            when (val result = communities.setPinned(id, pinned)) {
                is Outcome.Success -> _state.update { it.copy(post = result.data) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun commentGone(block: suspend () -> Outcome<Unit>) {
        viewModelScope.launch {
            when (val result = block()) {
                is Outcome.Success -> {
                    _state.update { state -> state.copy(post = state.post?.let { it.copy(commentCount = (it.commentCount - 1).coerceAtLeast(0)) }) }
                    version.update { it + 1 }
                }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    private fun postGone(block: suspend () -> Outcome<Unit>) {
        viewModelScope.launch {
            when (val result = block()) {
                is Outcome.Success -> _state.update { it.copy(gone = true) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }
}

data class JoinRequestsState(
    /** Answered here: `true` approved, `false` declined. */
    val decided: Map<String, Boolean> = emptyMap(),
    val error: AppError? = null,
)

@HiltViewModel
class JoinRequestsViewModel(val slug: String, private val communities: CommunityRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, communities: CommunityRepository) :
        this(handle.toRoute<JoinRequestsRoute>().slug, communities)

    val requests: Flow<PagingData<JoinRequest>> = communities.requests(slug).cachedIn(viewModelScope)

    private val _state = MutableStateFlow(JoinRequestsState())
    val state: StateFlow<JoinRequestsState> = _state.asStateFlow()

    fun decide(username: String, approve: Boolean) {
        if (username in _state.value.decided) return
        _state.update { it.copy(decided = it.decided + (username to approve), error = null) }
        viewModelScope.launch {
            (communities.decide(slug, username, approve) as? Outcome.Failure)?.let { failed ->
                _state.update { it.copy(decided = it.decided - username, error = failed.error) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}
