package com.vyra.feature.stories

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.Outcome
import com.vyra.core.data.Highlight
import com.vyra.core.data.StoryRepository
import com.vyra.core.data.StoryRing
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileStoriesState(
    val ring: StoryRing = StoryRing.NONE,
    /** `null` until loaded, or when they can't be seen. */
    val highlights: List<Highlight>? = null,
)

/** Stories and highlights on one person's profile. */
@HiltViewModel
class ProfileStoriesViewModel @Inject constructor(private val stories: StoryRepository) : ViewModel() {
    private val _state = MutableStateFlow(ProfileStoriesState())
    val state: StateFlow<ProfileStoriesState> = _state.asStateFlow()
    private var username: String? = null

    init {
        // Your own highlights changed somewhere else.
        viewModelScope.launch { stories.highlightChanges.drop(1).collect { load() } }
    }

    /** On opening, and whenever the profile comes back on screen. A failure just shows nothing. */
    fun show(username: String) {
        this.username = username
        load()
    }

    private fun load() {
        val name = username ?: return
        viewModelScope.launch {
            val ring = stories.ring(name)
            if (ring is Outcome.Success) _state.update { it.copy(ring = ring.data) }
        }
        viewModelScope.launch {
            val highlights = stories.highlights(name)
            if (highlights is Outcome.Success) _state.update { it.copy(highlights = highlights.data) }
        }
    }
}

@Composable
private fun profileStories(username: String): ProfileStoriesState {
    // One for each profile, shared by the photo and the highlights under it.
    val viewModel: ProfileStoriesViewModel = hiltViewModel(key = "profile-stories-$username")
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.show(username) }
    return state
}

/** The profile photo, with a ring when there are stories, which a tap opens. */
@Composable
fun ProfileStoryAvatar(user: User, size: Dp, onOpen: (String) -> Unit) {
    val state = profileStories(user.username)
    val ring = when (state.ring) {
        StoryRing.NONE -> null
        StoryRing.UNSEEN -> UnseenRing
        StoryRing.SEEN -> SolidColor(MaterialTheme.colorScheme.outlineVariant)
    }
    if (ring == null) {
        Avatar(user.avatarUrl, user.name, size)
        return
    }
    val description = stringResource(
        if (state.ring == StoryRing.UNSEEN) R.string.story_new else R.string.story_seen,
        user.username,
    )
    Avatar(
        user.avatarUrl,
        user.name,
        size,
        Modifier
            .clickable(role = Role.Button, onClickLabel = description) { onOpen(user.username) }
            .border(3.dp, ring, CircleShape)
            .padding(5.dp),
    )
}

/**
 * The highlight circles under a profile. On your own, a "New" circle comes first, and holding one
 * changes it. Nothing shows on someone else's profile without highlights.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileHighlights(
    username: String,
    isOwn: Boolean,
    onOpen: (Highlight) -> Unit,
    onNew: () -> Unit,
    onEdit: (Highlight) -> Unit,
) {
    val highlights = profileStories(username).highlights ?: return
    if (highlights.isEmpty() && !isOwn) return
    val edit = stringResource(R.string.edit_highlight)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (isOwn) {
            item(key = "new") {
                val label = stringResource(R.string.new_highlight)
                HighlightCircle(stringResource(R.string.new_highlight_short), Modifier.clearAndSetSemantics {
                    contentDescription = label
                    role = Role.Button
                    onClick {
                        onNew()
                        true
                    }
                }.clickable(onClick = onNew)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(64.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    ) { Icon(Icons.Filled.Add, contentDescription = null) }
                }
            }
        }
        items(highlights, key = { it.id }) { highlight ->
            val open = stringResource(R.string.open_highlight, highlight.title)
            HighlightCircle(
                highlight.title,
                Modifier
                    .combinedClickable(
                        onClick = { onOpen(highlight) },
                        onLongClick = if (isOwn) ({ onEdit(highlight) }) else null,
                    )
                    .clearAndSetSemantics {
                        contentDescription = open
                        role = Role.Button
                        onClick {
                            onOpen(highlight)
                            true
                        }
                        if (isOwn) {
                            onLongClick(edit) {
                                onEdit(highlight)
                                true
                            }
                        }
                    },
            ) {
                Avatar(
                    highlight.coverUrl,
                    highlight.title,
                    64.dp,
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(3.dp),
                )
            }
        }
    }
}

@Composable
private fun HighlightCircle(title: String, modifier: Modifier, circle: @Composable () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.width(76.dp).padding(vertical = 4.dp),
    ) {
        circle()
        Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
