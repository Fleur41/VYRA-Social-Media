package com.vyra.feature.notifications

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AppNotification
import com.vyra.core.data.Destination
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.NotificationKind
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.shortTime
import com.vyra.core.ui.text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val repository: NotificationRepository,
    private val people: PeopleRepository,
) : ViewModel() {
    val notifications = repository.notifications().cachedIn(viewModelScope)

    /** Follow back taps, by username, over what the list loaded. */
    private val _follows = MutableStateFlow(emptyMap<String, FollowStatus>())
    val follows: StateFlow<Map<String, FollowStatus>> = _follows.asStateFlow()

    private val _error = MutableStateFlow<AppError?>(null)
    val error: StateFlow<AppError?> = _error.asStateFlow()

    /** Follows, or takes back a follow or a request: the button shows the change at once. */
    fun toggleFollow(username: String, current: FollowStatus) {
        val follow = current == FollowStatus.NONE
        _follows.update { it + (username to if (follow) FollowStatus.FOLLOWING else FollowStatus.NONE) }
        viewModelScope.launch {
            when (val result = people.setFollowing(username, follow)) {
                // A private account makes it a request.
                is Outcome.Success -> _follows.update { it + (username to result.data) }
                is Outcome.Failure -> {
                    _follows.update { it + (username to current) }
                    _error.value = result.error
                }
            }
        }
    }

    fun errorShown() {
        _error.value = null
    }

    /**
     * What's on screen stays marked as new until the list loads again. Not only the top one counts:
     * opening a push marks just that notification read, and older ones may still be new.
     */
    fun onSeen(anyUnreadShown: Boolean) {
        if (anyUnreadShown || repository.unread.value > 0) viewModelScope.launch { repository.markAllRead() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    onBack: () -> Unit,
    onOpen: (Destination) -> Unit,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val items = viewModel.notifications.collectAsLazyPagingItems()
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val refresh = items.loadState.refresh
    // Only once they are really here: a list that failed to load wasn't seen.
    LaunchedEffect(refresh) {
        if (refresh is LoadState.NotLoading && items.itemCount > 0) {
            viewModel.onSeen(anyUnreadShown = items.itemSnapshotList.any { it?.isRead == false })
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val message = error?.text()
    LaunchedEffect(error) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.errorShown()
        }
    }
    // One "now" for the whole list, so the headings agree with each other.
    val now = remember(refresh) { Instant.now() }
    // Likes on one post are one row, even with other notifications between them.
    val loaded = items.itemSnapshotList.items
    val rows = remember(loaded, now) { fold(loaded, now) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.notifications)) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refresh is LoadState.Loading && items.itemCount > 0,
            onRefresh = items::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "prompt") { NotificationPrompt() }
                pagingStatus(items) {
                    ScreenMessage(
                        stringResource(R.string.no_notifications_title),
                        stringResource(R.string.no_notifications_body),
                    )
                }
                items(items.itemCount, key = items.itemKey { it.id }) { index ->
                    val notification = items[index] ?: return@items
                    val group = rows[notification.id] ?: listOf(notification)
                    // Folded into a row above: that row names this person.
                    if (group.isEmpty()) return@items
                    Column {
                        val before = if (index > 0) items.peek(index - 1) else null
                        val section = sectionOf(notification, now)
                        if (before == null || sectionOf(before, now) != section) SectionHeading(section)
                        NotificationRow(group, follows, viewModel::toggleFollow, onOpen)
                    }
                }
                pagingFooter(items)
            }
        }
    }
}

@Composable
private fun SectionHeading(section: Section) {
    Text(
        stringResource(
            when (section) {
                Section.NEW -> R.string.section_new
                Section.TODAY -> R.string.section_today
                Section.THIS_WEEK -> R.string.section_this_week
                Section.THIS_MONTH -> R.string.section_this_month
                Section.EARLIER -> R.string.section_earlier
            },
        ),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/**
 * One row: the photo (two, overlapping, for a group), the sentence with the names in bold and how long ago,
 * then the post's picture or a Follow back button.
 */
@Composable
private fun NotificationRow(
    group: List<AppNotification>,
    follows: Map<String, FollowStatus>,
    onFollow: (String, FollowStatus) -> Unit,
    onOpen: (Destination) -> Unit,
) {
    val notification = group.first()
    val actor = notification.actor
    val destination = notification.destination
    val people = group.mapNotNull { it.actor }.distinctBy { it.id }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (destination != null) Modifier.clickable { onOpen(destination) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val openActor = if (actor != null) Modifier.clickable { onOpen(Destination.Person(actor.username)) } else Modifier
        // Round for one photo; two overlapping ones keep their own shapes.
        Box(Modifier.then(if (people.size > 1) Modifier else Modifier.clip(CircleShape)).then(openActor)) {
            if (people.size > 1) {
                Box(Modifier.size(48.dp)) {
                    Avatar(people[1].avatarUrl, people[1].name, 34.dp)
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                    ) { Avatar(people[0].avatarUrl, people[0].name, 34.dp) }
                }
            } else {
                Avatar(actor?.avatarUrl, actor?.name ?: stringResource(DesignR.string.app_brand), 48.dp)
            }
        }
        Text(
            sentence(notification, people),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        val status = notification.followStatus
        when {
            notification.thumbnailUrl != null -> RemoteImage(
                notification.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
            )
            status != null && actor != null -> {
                val current = follows[actor.username] ?: status
                FollowButton(current) { onFollow(actor.username, current) }
            }
        }
    }
}

@Composable
private fun FollowButton(status: FollowStatus, onClick: () -> Unit) {
    val padding = PaddingValues(horizontal = 16.dp)
    val shape = RoundedCornerShape(8.dp)
    if (status == FollowStatus.NONE) {
        Button(onClick = onClick, shape = shape, contentPadding = padding, modifier = Modifier.height(34.dp)) {
            Text(stringResource(R.string.follow_back))
        }
    } else {
        FilledTonalButton(onClick = onClick, shape = shape, contentPadding = padding, modifier = Modifier.height(34.dp)) {
            Text(stringResource(if (status == FollowStatus.PENDING) R.string.requested else R.string.you_follow))
        }
    }
}

/** "amina liked your post. 2d", names in bold and the time greyed, as on Instagram. */
@Composable
private fun sentence(notification: AppNotification, people: List<User>): AnnotatedString {
    val resources = LocalResources.current
    val names = people.map { it.username }
    val text = when {
        people.size == 2 && notification.kind in TWO -> stringResource(TWO.getValue(notification.kind!!), names[0], names[1])
        people.size > 2 && notification.kind in OTHERS -> pluralStringResource(
            OTHERS.getValue(notification.kind!!), people.size - 1, names[0], people.size - 1,
        )
        else -> notification.kind?.text(
            resources, notification.actor?.username.orEmpty(), notification.community, notification.mission,
        ) ?: listOfNotNull(notification.actor?.let { "@${it.username}" }, notification.fallback).joinToString(" ")
    }
    val ago = shortTime(notification.createdAt)
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(text, names, ago, grey) {
        buildAnnotatedString {
            // "@amina" reads "amina", in bold.
            var at = 0
            val mentions = names.map { "@$it" }
            while (at < text.length) {
                val name = mentions.filter { text.startsWith(it, at) }.maxByOrNull { it.length }
                if (name != null) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name.drop(1)) }
                    at += name.length
                } else {
                    append(text[at])
                    at++
                }
            }
            withStyle(SpanStyle(color = grey)) { append(" $ago") }
        }
    }
}

private val TWO = mapOf(
    NotificationKind.LIKE to R.string.like_two,
    NotificationKind.COMMENT_LIKE to R.string.comment_like_two,
    NotificationKind.REPOST to R.string.repost_two,
)

private val OTHERS = mapOf(
    NotificationKind.LIKE to R.plurals.like_others,
    NotificationKind.COMMENT_LIKE to R.plurals.comment_like_others,
    NotificationKind.REPOST to R.plurals.repost_others,
)
