package com.vyra.feature.reels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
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
        topBar = { TopAppBar(title = { Text(stringResource(R.string.sound)) }, navigationIcon = { BackButton(onBack) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val sound = state.sound
        val error = state.error
        val modifier = Modifier.fillMaxSize().padding(padding)
        when {
            sound == null && error != null ->
                ScreenMessage(stringResource(R.string.sound_unavailable), error.text(), modifier, viewModel::load)
            sound == null -> LoadingRow(modifier)
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = modifier,
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Header(sound, state.isMine, viewModel, onUser, onUseSound)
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
                    reels[index]?.let { reel -> ReelTile(reel) { onPost(reel.id) } }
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
    onUseSound: (String) -> Unit,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(36.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(sound.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(
                    "@${sound.creator.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable(role = Role.Button) { onUser(sound.creator.username) }
                        .heightIn(min = 32.dp)
                        .padding(vertical = 4.dp),
                )
                Text(
                    pluralStringResource(R.plurals.sound_reel_count, sound.useCount, compactNumber(sound.useCount)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (sound.allowReuse) {
            VyraButton(text = stringResource(R.string.use_sound), onClick = { onUseSound(sound.id) }, modifier = Modifier.fillMaxWidth())
        } else if (!isMine) {
            Text(stringResource(R.string.sound_not_shared), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isMine) {
            SwitchLine(stringResource(R.string.sound_allow_reuse), sound.allowReuse, viewModel::setAllowReuse)
            SwitchLine(stringResource(R.string.sound_allow_download), sound.allowDownload, viewModel::setAllowDownload)
        }
    }
}

@Composable
private fun SwitchLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Switch) { onChange(!checked) },
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ReelTile(reel: Post, onClick: () -> Unit) {
    val media = reel.media.firstOrNull()
    val label = stringResource(R.string.reel_by, reel.author.username)
    Box(
        Modifier
            .aspectRatio(9f / 16f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = null, onClick = onClick),
    ) {
        RemoteImage(media?.imageUrl, media?.altText?.ifBlank { null } ?: label, Modifier.fillMaxSize())
    }
}
