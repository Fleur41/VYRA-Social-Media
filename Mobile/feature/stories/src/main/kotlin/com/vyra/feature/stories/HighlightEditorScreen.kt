package com.vyra.feature.stories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Story
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.R as UiR
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.appError
import com.vyra.core.ui.timeAgo
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Choose stories for a highlight and name it; or change or delete one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HighlightEditorScreen(onClose: () -> Unit, viewModel: HighlightEditorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val archive = viewModel.archive.collectAsLazyPagingItems()
    var deleting by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.done) { if (state.done) onClose() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (viewModel.isNew) R.string.new_highlight else R.string.edit_highlight), fontWeight = FontWeight.Bold)
                },
                navigationIcon = { BackButton(onClose) },
                actions = {
                    if (!viewModel.isNew) {
                        IconButton(onClick = { deleting = true }, enabled = !state.saving) {
                            Icon(Icons.Outlined.Delete, stringResource(R.string.delete_highlight))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.navigationBarsPadding().imePadding().padding(16.dp),
                ) {
                    // The cover is the first story chosen, as on Instagram.
                    val first = state.chosen.firstOrNull()
                    val cover = first?.let { id ->
                        (state.current.find { it.id == id } ?: archive.itemSnapshotList.items.find { it.id == id })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Cover(cover)
                        Box(Modifier.weight(1f)) {
                            VyraTextField(state.title, viewModel::onTitle, stringResource(R.string.highlight_name))
                        }
                    }
                    state.error?.let { ErrorMessage(it.text()) }
                    VyraButton(
                        text = pluralStringResource(R.plurals.save_highlight, state.chosen.size, state.chosen.size),
                        onClick = viewModel::save,
                        enabled = state.canSave || state.saving,
                        loading = state.saving,
                    )
                }
            }
        },
    ) { padding ->
        val error = state.loadError
        when {
            error != null -> Box(Modifier.padding(padding)) { RetryRow(error, viewModel::retry) }
            !state.loaded -> Box(Modifier.padding(padding)) { LoadingRow() }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                heading("current-title", R.string.stories_last_day)
                if (state.current.isEmpty()) hint("current-none", R.string.no_current_stories)
                items(state.current, key = { "c-${it.id}" }) { Tile(it, state.chosen, viewModel::toggle) }
                heading("archive-title", R.string.story_archive)
                state.archiveOn?.let { on ->
                    item(key = "archive-switch", span = { GridItemSpan(maxLineSpan) }) { ArchiveSwitch(on, viewModel::setArchive) }
                }
                archiveTiles(archive, state.chosen, viewModel::toggle)
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_highlight_question)) },
            text = { Text(stringResource(R.string.delete_highlight_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        viewModel.delete()
                    },
                ) { Text(stringResource(UiR.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(UiR.string.cancel)) } },
        )
    }
}

private fun LazyGridScope.heading(key: String, text: Int) = item(key = key, span = { GridItemSpan(maxLineSpan) }) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

private fun LazyGridScope.hint(key: String, text: Int) = item(key = key, span = { GridItemSpan(maxLineSpan) }) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

private fun LazyGridScope.archiveTiles(archive: LazyPagingItems<Story>, chosen: List<String>, onToggle: (Story) -> Unit) {
    val refresh = archive.loadState.refresh
    when {
        refresh.appError != null -> item(key = "archive-error", span = { GridItemSpan(maxLineSpan) }) {
            RetryRow(refresh.appError!!, archive::retry)
        }
        archive.itemCount == 0 && archive.loadState.append.endOfPaginationReached ->
            hint("archive-none", R.string.archive_empty)
    }
    items(archive.itemCount, key = archive.itemKey { "a-${it.id}" }) { index ->
        archive[index]?.let { Tile(it, chosen, onToggle) }
    }
    archive.loadState.append.appError?.let { error ->
        item(key = "archive-more-error", span = { GridItemSpan(maxLineSpan) }) { RetryRow(error, archive::retry) }
    }
}

/** Off, stories go after their day unless they're in a highlight. */
@Composable
private fun ArchiveSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!on) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.keep_stories))
            Text(
                stringResource(R.string.keep_stories_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** The highlight's cover: the first story chosen, or an empty ring until there is one. */
@Composable
private fun Cover(story: Story?) {
    val url = story?.mediaUrl?.takeIf { !story.isVideo }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(56.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (url != null) {
            RemoteImage(url, null, Modifier.fillMaxSize())
        } else if (story != null) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(24.dp))
        }
    }
}

/** A story to choose, with its date at the top, as in Instagram's archive, and its place in the highlight once chosen. */
@Composable
private fun Tile(story: Story, chosen: List<String>, onToggle: (Story) -> Unit) {
    val place = chosen.indexOf(story.id)
    val description = stringResource(if (story.isVideo) R.string.story_video_from else R.string.story_photo_from, timeAgo(story.createdAt))
    val locale = LocalConfiguration.current.locales[0]
    val day = remember(story.createdAt, locale) {
        val date = story.createdAt.atZone(ZoneId.systemDefault())
        DateTimeFormatter.ofPattern("d", locale).format(date) to DateTimeFormatter.ofPattern("MMM", locale).format(date)
    }
    Box(
        Modifier
            .aspectRatio(9f / 16f)
            .background(Color.Black)
            .clickable { onToggle(story) }
            .clearAndSetSemantics {
                contentDescription = story.altText.ifBlank { story.caption.ifBlank { description } }
                role = Role.Checkbox
                toggleableState = ToggleableState(place >= 0)
            },
    ) {
        val url = story.mediaUrl
        if (!story.isVideo && url != null) {
            RemoteImage(url, null, Modifier.fillMaxSize())
        } else {
            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(40.dp))
        }
        // Chosen stories go lighter, so the choice shows at a glance.
        if (place >= 0) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.3f)))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(day.first, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(day.second, style = MaterialTheme.typography.labelSmall)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .size(24.dp)
                .then(
                    if (place >= 0) {
                        Modifier.clip(CircleShape).background(VyraColors.Action)
                    } else {
                        Modifier.border(1.5.dp, Color.White, CircleShape).background(Color.Black.copy(alpha = 0.25f), CircleShape)
                    },
                ),
        ) {
            if (place >= 0) {
                Text(
                    "${place + 1}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
