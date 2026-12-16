package com.vyra.feature.stories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.StoryPerson
import com.vyra.core.data.StoryRepository
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.VyraColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TrayState(
    val myName: String = "",
    val myPhoto: String? = null,
    /** Your username if you have stories right now. */
    val myStories: String? = null,
    val others: List<StoryPerson> = emptyList(),
)

@HiltViewModel
class StoryTrayViewModel @Inject constructor(
    private val stories: StoryRepository,
    accounts: AccountRepository,
    people: PeopleRepository,
) : ViewModel() {
    val state: StateFlow<TrayState> = combine(stories.people, accounts.account) { all, me ->
        TrayState(
            myName = me?.displayName?.ifBlank { me.username }.orEmpty(),
            myPhoto = me?.avatarUrl,
            myStories = all.firstOrNull { it.user.id == me?.id }?.user?.username,
            // New stories first, as on Instagram; otherwise the server's order stays.
            others = all.filter { it.user.id != me?.id }.sortedByDescending { it.hasUnseen },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrayState())

    init {
        // Following or blocking someone changes whose stories belong here.
        viewModelScope.launch { people.followChanges.drop(1).collect { stories.refreshPeople() } }
    }

    /** Offline nothing changes here; the feed below explains why. */
    fun refresh() {
        viewModelScope.launch { stories.refreshPeople() }
    }
}

/** The circles at the top of Home: your own story, then the people you follow. */
@Composable
fun StoryTray(onOpen: (String) -> Unit, onCreate: () -> Unit, viewModel: StoryTrayViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refresh() }
    LazyRow(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item(key = "me") {
            val mine = state.myStories
            Circle(
                name = stringResource(R.string.your_story),
                initial = state.myName,
                photo = state.myPhoto,
                ring = if (mine != null) SolidColor(MaterialTheme.colorScheme.outlineVariant) else null,
                description = stringResource(if (mine != null) R.string.your_story else R.string.add_story),
                showPlus = mine == null,
                onClick = { if (mine != null) onOpen(mine) else onCreate() },
            )
        }
        items(state.others, key = { it.user.id }) { person ->
            Circle(
                name = person.user.username,
                initial = person.user.name,
                photo = person.user.avatarUrl,
                ring = if (person.hasUnseen) UnseenRing else SolidColor(MaterialTheme.colorScheme.outlineVariant),
                seen = !person.hasUnseen,
                description = stringResource(
                    if (person.hasUnseen) R.string.story_new else R.string.story_seen,
                    person.user.username,
                ),
                onClick = { onOpen(person.user.username) },
            )
        }
    }
}

internal val UnseenRing = Brush.linearGradient(VyraColors.Spectrum)

@Composable
private fun Circle(
    name: String,
    initial: String,
    photo: String?,
    ring: Brush?,
    description: String,
    onClick: () -> Unit,
    showPlus: Boolean = false,
    seen: Boolean = false,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .width(86.dp)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    onClick()
                    true
                }
            },
    ) {
        Box {
            // Seen rings are thin and grey, new ones thick and bright, with a gap before the photo either way.
            Avatar(
                photo,
                initial,
                72.dp,
                Modifier
                    .then(if (ring != null) Modifier.border(if (seen) 1.dp else 2.5.dp, ring, CircleShape) else Modifier)
                    .padding(5.dp),
            )
            if (showPlus) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape)
                        .padding(3.dp)
                        .background(VyraColors.Violet, CircleShape)
                        .padding(2.dp),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            color = if (seen) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
