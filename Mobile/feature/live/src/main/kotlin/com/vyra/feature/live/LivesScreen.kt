package com.vyra.feature.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Live
import com.vyra.core.data.LiveAudience
import com.vyra.core.data.LiveStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val LiveRed = Color(0xFFE5484D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivesScreen(onBack: () -> Unit, onLive: (String) -> Unit, onGoLive: () -> Unit, viewModel: LivesViewModel = hiltViewModel()) {
    val onAir = viewModel.onAir.collectAsLazyPagingItems()
    val comingUp = viewModel.comingUp.collectAsLazyPagingItems()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Saved, because this screen is thrown away while a live is open on top of it.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) viewModel.refresh()
        shown = true
        onPauseOrDispose {}
    }
    val goLive = stringResource(R.string.go_live)
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lives)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onGoLive,
                icon = { Icon(Icons.Outlined.Videocam, contentDescription = null) },
                text = { Text(goLive) },
                // Its text isn't read out by itself.
                modifier = Modifier.semantics { contentDescription = goLive },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.on_air)) })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.coming_up)) })
            }
            LiveList(
                if (tab == 0) onAir else comingUp,
                empty = stringResource(if (tab == 0) R.string.nobody_live else R.string.nothing_coming),
                onLive = onLive,
            )
        }
    }
}

@Composable
private fun LiveList(lives: LazyPagingItems<Live>, empty: String, onLive: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        pagingStatus(lives) {
            Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
        items(lives.itemCount, key = lives.itemKey { it.id }) { index ->
            lives[index]?.let { live -> LiveRow(live) { onLive(live.id) } }
        }
        pagingFooter(lives)
    }
}

@Composable
private fun LiveRow(live: Live, onClick: () -> Unit) {
    val details = listOfNotNull(
        "@${live.host.username}",
        live.communityName,
        if (live.status == LiveStatus.LIVE) {
            pluralStringResource(R.plurals.watching, live.viewerCount, live.viewerCount)
        } else {
            live.scheduledFor?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())) }
        },
    ).joinToString(" · ")
    ListItem(
        headlineContent = { Text(live.title, maxLines = 2) },
        supportingContent = { Text(details) },
        leadingContent = { Avatar(live.host.avatarUrl, live.host.name, 48.dp) },
        trailingContent = if (live.status == LiveStatus.LIVE) {
            { LiveBadge() }
        } else {
            null
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun LiveBadge(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.live_badge),
        color = Color.White,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier.background(LiveRed, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoLiveScreen(onBack: () -> Unit, onCreated: (String) -> Unit, viewModel: GoLiveViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) { if (errorText != null) snackbar.showSnackbar(errorText) }
    LaunchedEffect(state.createdId) {
        state.createdId?.let {
            viewModel.opened()
            onCreated(it)
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.go_live)) }, navigationIcon = { BackButton(onBack) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            OutlinedTextField(
                state.title,
                viewModel::onTitle,
                label = { Text(stringResource(R.string.live_title)) },
                supportingText = { Text(stringResource(R.string.live_title_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.who_can_watch), style = MaterialTheme.typography.titleSmall)
            val choices = listOf(LiveAudience.PUBLIC, LiveAudience.FOLLOWERS)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                choices.forEachIndexed { index, audience ->
                    SegmentedButton(
                        selected = state.audience == audience,
                        onClick = { viewModel.onAudience(audience) },
                        shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    ) { Text(stringResource(if (audience == LiveAudience.PUBLIC) R.string.audience_everyone else R.string.audience_followers)) }
                }
            }
            Text(
                stringResource(if (state.audience == LiveAudience.PUBLIC) R.string.audience_everyone_note else R.string.audience_followers_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            // The whole row is the switch, so a screen reader names it by its text.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(state.chatEnabled, role = Role.Switch, onValueChange = viewModel::onChat),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_chat))
                    Text(stringResource(R.string.live_chat_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Switch(state.chatEnabled, onCheckedChange = null)
            }
            Text(stringResource(R.string.go_live_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            VyraButton(
                stringResource(R.string.next),
                viewModel::create,
                enabled = state.canCreate,
                loading = state.creating,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
