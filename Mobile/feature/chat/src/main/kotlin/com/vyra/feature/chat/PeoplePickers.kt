package com.vyra.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus

/** One person for a chat, more for a group. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(onBack: () -> Unit, onChat: (String) -> Unit, viewModel: NewChatViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    val people = viewModel.results.collectAsLazyPagingItems()
    LaunchedEffect(state.chatId) { state.chatId?.let(onChat) }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.new_chat), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
        bottomBar = { if (state.chosen.isNotEmpty()) CreateBar(state, viewModel) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "search") { SearchField(query, viewModel::onQuery, stringResource(R.string.search_people)) }
            item(key = "hint") {
                Text(
                    stringResource(R.string.group_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            peopleRows(people, query, myId) { user ->
                val chosen = state.chosen.any { it.id == user.id }
                PersonRow(
                    user,
                    onClick = { viewModel.toggle(user) },
                    modifier = Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(chosen)
                    },
                ) { RoundCheck(chosen) }
            }
        }
    }
}

/** Instagram's round tick: an empty ring, filled with the brand colours once chosen. */
@Composable
private fun RoundCheck(chosen: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .then(
                if (chosen) {
                    Modifier.background(VyraColors.Action)
                } else {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                },
            ),
    ) {
        if (chosen) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun CreateBar(state: NewChatState, viewModel: NewChatViewModel) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.navigationBarsPadding().imePadding().padding(16.dp),
        ) {
            // The people chosen so far, each with a small cross to take them off.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.chosen, key = { it.id }) { user ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(64.dp)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.remove_person, user.name)) {
                                viewModel.toggle(user)
                            },
                    ) {
                        Box {
                            Avatar(user.avatarUrl, user.name, 52.dp)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                            ) { Icon(Icons.Filled.Close, null, Modifier.size(12.dp)) }
                        }
                        Text(
                            user.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            if (state.isGroup) VyraTextField(state.title, viewModel::onTitle, stringResource(R.string.group_name))
            state.error?.let { ErrorMessage(it.text()) }
            VyraButton(
                text = stringResource(if (state.isGroup) R.string.create_group else R.string.open_chat),
                onClick = viewModel::create,
                enabled = state.canCreate || state.creating,
                loading = state.creating,
            )
        }
    }
}

/** Sends a post to chats and people, each with its own button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendPostScreen(onBack: () -> Unit, viewModel: SendPostViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    val people = viewModel.results.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val message = state.error?.text()
    LaunchedEffect(state.error) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.errorShown()
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.send_to), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding()) {
            item(key = "search") { SearchField(query, viewModel::onQuery, stringResource(R.string.search_people)) }
            items(recent, key = { "chat-${it.id}" }) { chat ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    ChatAvatar(chat, 48.dp)
                    Text(
                        chat.name(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    SendButton(state.deliveries[chat.person?.username ?: chat.id]) { viewModel.send(chat) }
                }
            }
            val known = recent.mapNotNullTo(mutableSetOf()) { it.person?.id }
            peopleRows(people, query, myId, hidden = known) { user ->
                PersonRow(user, onClick = { viewModel.send(user) }) {
                    SendButton(state.deliveries[user.username]) { viewModel.send(user) }
                }
            }
        }
    }
}

/** Instagram's small Send, which turns grey once sent. */
@Composable
private fun SendButton(delivery: Delivery?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val padding = PaddingValues(horizontal = 16.dp)
    val modifier = Modifier.height(32.dp).widthIn(min = 72.dp)
    val content: @Composable () -> Unit = {
        if (delivery == Delivery.SENDING) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Text(
                stringResource(if (delivery == Delivery.SENT) R.string.sent_to else R.string.send),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
    if (delivery == null) {
        Button(onClick, modifier, shape = shape, contentPadding = padding) { content() }
    } else {
        FilledTonalButton(
            onClick = {},
            modifier = modifier,
            enabled = false,
            shape = shape,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) { content() }
    }
}

internal fun LazyListScope.peopleRows(
    people: LazyPagingItems<User>,
    query: String,
    myId: String?,
    hidden: Set<String> = emptySet(),
    row: @Composable (User) -> Unit,
) {
    pagingStatus(people) {
        Hint(stringResource(if (query.isBlank()) R.string.follow_someone else R.string.no_people))
    }
    items(people.itemCount, key = people.itemKey { it.id }) { index ->
        people[index]?.takeIf { it.id != myId && it.id !in hidden }?.let { row(it) }
    }
    pagingFooter(people)
}
