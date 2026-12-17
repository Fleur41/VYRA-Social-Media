package com.vyra.feature.reels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Post
import com.vyra.core.data.Sound
import com.vyra.core.data.SoundRepository
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraIcons
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PostTile
import com.vyra.core.ui.appError
import com.vyra.core.ui.compactNumber
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** A reel's sound, and the reels that use it. */
@Serializable
data class SoundRoute(val id: String)

data class SoundState(
    val sound: Sound? = null,
    val error: AppError? = null,
    /** Only the creator may change who uses or downloads the sound. */
    val isMine: Boolean = false,
    val changeError: AppError? = null,
)

@HiltViewModel
class SoundViewModel(
    private val route: SoundRoute,
    private val sounds: SoundRepository,
    private val accounts: AccountRepository,
) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, sounds: SoundRepository, accounts: AccountRepository) :
        this(handle.toRoute<SoundRoute>(), sounds, accounts)

    private val _state = MutableStateFlow(SoundState())
    val state: StateFlow<SoundState> = _state.asStateFlow()

    val reels: Flow<PagingData<Post>> = sounds.reels(route.id).cachedIn(viewModelScope)

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val me = accounts.account.first()?.id
            _state.update { state ->
                when (val result = sounds.sound(route.id)) {
                    is Outcome.Success -> state.copy(sound = result.data, isMine = result.data.creator.id == me)
                    is Outcome.Failure -> state.copy(error = result.error)
                }
            }
        }
    }

    private var shown = false

    /** Coming back, say after making a reel with this sound, shows the new count. */
    fun resumed(refreshReels: () -> Unit) {
        if (!shown) {
            shown = true
            return
        }
        load()
        refreshReels()
    }

    fun setAllowReuse(on: Boolean) = change(allowReuse = on)

    fun setAllowDownload(on: Boolean) = change(allowDownload = on)

    /** Shows the change at once and takes it back if the server refuses it. */
    private fun change(allowReuse: Boolean? = null, allowDownload: Boolean? = null) {
        val before = _state.value.sound ?: return
        val wanted = before.copy(
            allowReuse = allowReuse ?: before.allowReuse,
            allowDownload = allowDownload ?: before.allowDownload,
        )
        _state.update { it.copy(sound = wanted, changeError = null) }
        viewModelScope.launch {
            val result = sounds.change(route.id, allowReuse, allowDownload)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(sound = result.data)
                    is Outcome.Failure -> it.copy(sound = before, changeError = result.error)
                }
            }
        }
    }

    fun changeErrorShown() = _state.update { it.copy(changeError = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onUseSound: (String) -> Unit,
    viewModel: SoundViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reels = viewModel.reels.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.resumed(reels::refresh) }
    val changeError = state.changeError?.text()
    LaunchedEffect(changeError) {
        if (changeError != null) {
            snackbar.showSnackbar(changeError)
            viewModel.changeErrorShown()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.sound), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
        // Instagram's "Use audio": a pill floating over the reels.
        floatingActionButton = {
            val sound = state.sound
            if (sound != null && sound.allowReuse) UseSoundButton { onUseSound(sound.id) }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        val sound = state.sound
        val error = state.error
        val modifier = Modifier.fillMaxSize().padding(padding)
        when {
            sound == null && error != null ->
                ScreenMessage(stringResource(R.string.sound_unavailable), error.text(), modifier, viewModel::load)
            sound == null -> LoadingRow(modifier)
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
                // Room under the last row for the floating button.
                contentPadding = PaddingValues(bottom = 88.dp),
                modifier = modifier,
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Header(sound, state.isMine, viewModel, onUser)
                }
                val refresh = reels.loadState.refresh
                refresh.appError?.let { problem ->
                    item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                        ScreenMessage(stringResource(R.string.sound_reels_failed), problem.text(), onRetry = reels::retry)
                    }
                }
                if (refresh is LoadState.Loading && reels.itemCount == 0) {
                    item(key = "loading", span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
                }
                items(reels.itemCount, key = reels.itemKey { it.id }) { index ->
                    reels[index]?.let { reel ->
                        PostTile(reel, onClick = { onPost(reel.id) }, modifier = Modifier.aspectRatio(9f / 16f), showViews = true, markReels = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(
    sound: Sound,
    isMine: Boolean,
    viewModel: SoundViewModel,
    onUser: (String) -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(VyraColors.Action),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    sound.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clickable(role = Role.Button) { onUser(sound.creator.username) }
                        .heightIn(min = 32.dp),
                ) {
                    Avatar(sound.creator.avatarUrl, sound.creator.name, 20.dp)
                    Text(sound.creator.username, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    pluralStringResource(R.plurals.sound_reel_count, sound.useCount, compactNumber(sound.useCount)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!sound.allowReuse && !isMine) {
            Text(stringResource(R.string.sound_not_shared), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isMine) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                SwitchLine(stringResource(R.string.sound_allow_reuse), sound.allowReuse, viewModel::setAllowReuse)
                HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchLine(stringResource(R.string.sound_allow_download), sound.allowDownload, viewModel::setAllowDownload)
            }
        }
    }
}

@Composable
private fun UseSoundButton(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(VyraColors.Action)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp),
    ) {
        Icon(VyraIcons.Reels, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.use_sound), color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 16.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
