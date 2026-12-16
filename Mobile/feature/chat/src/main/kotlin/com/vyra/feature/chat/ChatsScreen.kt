package com.vyra.feature.chat

import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.heading
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.Chat
import com.vyra.core.data.ChatBox
import com.vyra.core.data.ChatList
import com.vyra.core.data.MessageKind
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.RetryWhenBackOnline
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.shortTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(
    onChat: (String) -> Unit,
    onNewChat: () -> Unit,
    onRequests: () -> Unit,
    onCalls: () -> Unit,
    prompt: @Composable () -> Unit,
    viewModel: ChatsViewModel = hiltViewModel(),
) {
    val inbox by viewModel.inbox.collectAsStateWithLifecycle()
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chats)) },
                actions = {
                    IconButton(onClick = onCalls) { Icon(Icons.Outlined.Call, stringResource(R.string.chat_calls)) }
                    IconButton(onClick = onNewChat) { Icon(Icons.Outlined.Edit, stringResource(R.string.new_chat)) }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && inbox.isLoaded,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            val found = inbox.chats.filter { it.matches(query.trim()) }
            LazyColumn(Modifier.fillMaxSize().imePadding()) {
                item(key = "prompt") { prompt() }
                if (inbox.chats.isNotEmpty()) {
                    item(key = "search") { SearchField(query, { query = it }, stringResource(R.string.search_chats)) }
                }
                if (inbox.chats.isNotEmpty() || requests.chats.isNotEmpty()) {
                    item(key = "header") { MessagesHeader(requests.chats.size, onRequests) }
                }
                chatRows(inbox, found, state, viewModel::refresh, { viewModel.loadMore(ChatBox.INBOX) }, onChat) {
                    if (query.isBlank()) {
                        ScreenMessage(
                            stringResource(R.string.no_chats_title),
                            stringResource(R.string.no_chats_body),
                            Modifier.fillParentMaxSize(),
                        )
                    } else {
                        Hint(stringResource(R.string.no_chats_found, query.trim()))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRequestsScreen(onBack: () -> Unit, onChat: (String) -> Unit, viewModel: ChatsViewModel = hiltViewModel()) {
    val requests by viewModel.requests.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.message_requests)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "about") { Hint(stringResource(R.string.requests_body)) }
            val more = { viewModel.loadMore(ChatBox.REQUESTS) }
            chatRows(requests, requests.chats, state, viewModel::refresh, more, onChat) {
                Hint(stringResource(R.string.no_requests))
            }
        }
    }
}

private fun Chat.matches(query: String) = query.isEmpty() || title.contains(query, ignoreCase = true) ||
    others.any { it.user.name.contains(query, ignoreCase = true) || it.user.username.contains(query, ignoreCase = true) }

private fun LazyListScope.chatRows(
    list: ChatList,
    shown: List<Chat>,
    state: ChatListState,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onChat: (String) -> Unit,
    empty: @Composable LazyItemScope.() -> Unit,
) {
    val error = state.error
    if (error != null && list.isLoaded) {
        // What's here from before stays on screen under the message.
        item(key = "error") {
            RetryWhenBackOnline(onRetry)
            ErrorMessage(error.text(), Modifier.padding(16.dp))
        }
    }
    when {
        !list.isLoaded && error != null -> item(key = "failed") { RetryRow(error, onRetry) }
        !list.isLoaded -> item(key = "loading") { LoadingRow() }
        shown.isEmpty() && !list.hasMore -> item(key = "empty") { empty() }
    }
    items(shown, key = { it.id }) { chat -> ChatRow(chat) { onChat(chat.id) } }
    if (list.hasMore) {
        item(key = "more") {
            LaunchedEffect(list.chats.size) { onMore() }
            LoadingRow()
        }
    }
}

/** "Messages" on the left, and the way to message requests on the right. */
@Composable
private fun MessagesHeader(requests: Int, onRequests: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
    ) {
        Text(
            stringResource(R.string.messages_header),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(onClick = onRequests) {
            Text(
                if (requests > 0) stringResource(R.string.requests_link_count, requests) else stringResource(R.string.requests_link),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ChatRow(chat: Chat, onClick: () -> Unit) {
    val isNew = chat.unread > 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        ChatAvatar(chat, 56.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    chat.name(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isNew) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (chat.person?.isVerified == true) VerifiedBadge()
                if (chat.isMuted) {
                    Icon(
                        Icons.Outlined.NotificationsOff,
                        stringResource(R.string.muted),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            // "Message · 2d": the preview gives way first, the time always shows.
            val previewColor = if (isNew) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            val previewWeight = if (isNew) FontWeight.Bold else null
            Row {
                Text(
                    chat.preview(),
                    color = previewColor,
                    fontWeight = previewWeight,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    " · " + shortTime(chat.lastActivity),
                    color = previewColor,
                    fontWeight = previewWeight,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                )
            }
        }
        if (isNew) {
            val description = pluralStringResource(R.plurals.unread_messages, chat.unread, chat.unread)
            Box(
                Modifier
                    .size(10.dp)
                    .background(VyraColors.Violet, CircleShape)
                    .semantics { contentDescription = description },
            )
        }
    }
}

@Composable
private fun Chat.preview(): String {
    val message = lastMessage ?: return ""
    val summary = message.summary()
    val sender = message.sender
    return when {
        message.kind == MessageKind.SYSTEM || message.isUnsent -> summary
        message.isOwn -> stringResource(R.string.you_said, summary)
        isGroup && sender != null -> stringResource(R.string.someone_said, sender.name, summary)
        else -> summary
    }
}
