package com.vyra.feature.live

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Community
import com.vyra.core.data.Live
import com.vyra.core.data.LiveAudience
import com.vyra.core.data.LiveStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PickDate
import com.vyra.core.ui.PickTime
import com.vyra.core.ui.dayText
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal val LiveRed = Color(0xFFE5484D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LivesScreen(onBack: () -> Unit, onLive: (String) -> Unit, onGoLive: (LiveCommunity?) -> Unit, viewModel: LivesViewModel = hiltViewModel()) {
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
                title = {
                    Text(
                        viewModel.community?.let { stringResource(R.string.live_in_community, it.name) } ?: stringResource(R.string.lives),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = viewModel::refresh) { Icon(Icons.Outlined.Refresh, stringResource(R.string.refresh)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onGoLive(viewModel.community) },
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

/** Two tall cards a row, as Instagram shows lives, inside a list so loading more works as everywhere else. */
@Composable
private fun LiveList(lives: LazyPagingItems<Live>, empty: String, onLive: (String) -> Unit) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        pagingStatus(lives) {
            Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        items((lives.itemCount + 1) / 2, key = { row -> lives.peek(row * 2)?.id ?: "row-$row" }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (index in row * 2 until minOf(row * 2 + 2, lives.itemCount)) {
                    val live = lives[index]
                    Box(Modifier.weight(1f)) { if (live != null) LiveCard(live) { onLive(live.id) } }
                }
                // An odd last card keeps its half width.
                if (row * 2 + 1 >= lives.itemCount) Spacer(Modifier.weight(1f))
            }
        }
        pagingFooter(lives)
    }
}

@Composable
private fun LiveCard(live: Live, onClick: () -> Unit) {
    val onAir = live.status == LiveStatus.LIVE
    // On air, the count is already on the badge; coming up, when it starts.
    val details = if (onAir) null else live.scheduledFor?.let { startText(it) }
    val watching = pluralStringResource(R.plurals.watching, live.viewerCount, live.viewerCount)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(9f / 14f)
            .clip(RoundedCornerShape(16.dp))
            .background(VyraColors.Night)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        // No picture of the live itself until it's watched: the host's photo, blurred, stands in.
        val photo = live.host.avatarUrl
        if (photo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RemoteImage(photo, contentDescription = null, modifier = Modifier.fillMaxSize().blur(32.dp))
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.75f))),
            ),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        ) {
            if (onAir) {
                LiveBadge()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                        // Read out as "42 watching", not a bare number.
                        .clearAndSetSemantics { contentDescription = watching }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(" ${live.viewerCount}", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        // A ring in the live colour, like a live story ring on Instagram.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.Center).size(84.dp).border(3.dp, if (onAir) LiveRed else Color.White.copy(alpha = 0.6f), CircleShape),
        ) { Avatar(live.host.avatarUrl, live.host.name, 72.dp) }
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(live.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull("@${live.host.username}", live.communityName).joinToString(" · "),
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (details != null) {
                Text(details, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun startText(at: Instant): String {
    val local = at.atZone(ZoneId.systemDefault())
    return dayText(local.toLocalDate()) + ", " + timeText(local.toLocalTime())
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
    val errorText = state.error?.reason()
    LaunchedEffect(errorText) { if (errorText != null) snackbar.showSnackbar(errorText) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var dating by rememberSaveable { mutableStateOf(false) }
    if (choosing) {
        CommunityChoice(viewModel.communities.collectAsLazyPagingItems(), onDismiss = { choosing = false }) {
            viewModel.onCommunity(it)
            choosing = false
        }
    }
    if (dating) {
        PickWhen(state.date, state.time, viewModel.today(), onDismiss = { dating = false }) { date, time ->
            viewModel.onWhen(date, time)
            dating = false
        }
    }
    LaunchedEffect(state.createdId) {
        state.createdId?.let {
            viewModel.opened()
            onCreated(it)
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.go_live), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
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
            val choices = LiveAudience.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                choices.forEachIndexed { index, audience ->
                    SegmentedButton(
                        selected = state.audience == audience,
                        onClick = { viewModel.onAudience(audience) },
                        shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    ) {
                        val label = when (audience) {
                            LiveAudience.PUBLIC -> R.string.audience_everyone
                            LiveAudience.FOLLOWERS -> R.string.audience_followers
                            LiveAudience.COMMUNITY -> R.string.audience_community
                        }
                        Text(stringResource(label), maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp))
                    }
                }
            }
            if (state.audience == LiveAudience.COMMUNITY) {
                ChoiceRow(
                    label = stringResource(R.string.audience_community),
                    value = state.community?.name,
                    onPick = { choosing = true },
                )
            }
            val audienceNote = when (state.audience) {
                LiveAudience.PUBLIC -> R.string.audience_everyone_note
                LiveAudience.FOLLOWERS -> R.string.audience_followers_note
                LiveAudience.COMMUNITY -> R.string.audience_community_note
            }
            Text(
                stringResource(audienceNote),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(stringResource(R.string.live_when), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to R.string.live_now, true to R.string.live_later).forEachIndexed { index, (later, label) ->
                    SegmentedButton(
                        selected = state.later == later,
                        onClick = { viewModel.onLater(later) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                    ) { Text(stringResource(label)) }
                }
            }
            if (state.later) {
                val date = state.date
                val time = state.time
                ChoiceRow(
                    label = stringResource(R.string.live_starts),
                    value = if (date != null && time != null) dayText(date) + ", " + timeText(time) else null,
                    onPick = { dating = true },
                )
                if (state.tooEarly) {
                    Text(stringResource(R.string.live_time_passed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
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
            Text(stringResource(if (state.audience == LiveAudience.COMMUNITY) R.string.go_live_community_note else R.string.go_live_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            VyraButton(
                stringResource(if (state.later) R.string.live_plan else R.string.next),
                viewModel::create,
                enabled = state.canCreate,
                loading = state.creating,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ChoiceRow(label: String, value: String?, onPick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (value != null) Text(value, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = onPick) { Text(stringResource(if (value == null) R.string.live_choose else R.string.live_change)) }
    }
}

/** The day, then the time. */
@Composable
internal fun PickWhen(date: LocalDate?, time: LocalTime?, today: LocalDate, onDismiss: () -> Unit, onPicked: (LocalDate, LocalTime) -> Unit) {
    var day by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val chosen = day
    if (chosen == null) {
        PickDate(date ?: today, today, onDismiss) { day = it }
    } else {
        PickTime(stringResource(R.string.live_start_time), time, onDismiss) { onPicked(chosen, it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunityChoice(communities: LazyPagingItems<Community>, onDismiss: () -> Unit, onChoose: (Community) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.live_choose_community),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn {
            pagingStatus(communities) {
                Text(stringResource(R.string.live_no_communities), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            items(communities.itemCount, key = communities.itemKey { it.id }) { index ->
                communities[index]?.let { community ->
                    Text(
                        community.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onChoose(community) }.padding(16.dp),
                    )
                }
            }
            pagingFooter(communities)
        }
    }
}
