package com.vyra.feature.communities

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import com.vyra.core.designsystem.VyraIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Community
import com.vyra.core.data.MAX_TOPICS
import com.vyra.core.data.topicsOf
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus

/**
 * Communities, in Instagram's style: a search pill, Discover and Yours, and a compact Join button on each row, like
 * Follow on a person.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunitiesScreen(
    onBack: () -> Unit,
    onCommunity: (String) -> Unit,
    onNew: () -> Unit,
    viewModel: CommunitiesViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val joined by viewModel.joined.collectAsStateWithLifecycle()
    val joining by viewModel.joining.collectAsStateWithLifecycle()
    val discover = viewModel.discover.collectAsLazyPagingItems()
    val mine = viewModel.mine.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val error by viewModel.error.collectAsStateWithLifecycle()
    val errorText = error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.errorShown()
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Joining or leaving one changes this list.
    LaunchedEffect(Unit) { viewModel.refreshMine() }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.communities), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = onNew) { Icon(VyraIcons.Create, stringResource(R.string.new_community)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.discover)) })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.your_communities)) })
            }
            if (tab == 0) {
                TextField(
                    value = query,
                    onValueChange = viewModel::onQuery,
                    placeholder = { Text(stringResource(R.string.search_communities)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear_search)) }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp),
                )
                CommunityList(discover, joined, joining, onCommunity, viewModel::join) {
                    Empty(if (query.isBlank()) R.string.no_communities else R.string.no_communities_found)
                }
            } else {
                CommunityList(mine, joined, joining, onCommunity, onJoin = null) { Empty(R.string.no_communities_yours) }
            }
        }
    }
}

@Composable
private fun CommunityList(
    items: LazyPagingItems<Community>,
    joined: Map<String, Community>,
    joining: Set<String>,
    onCommunity: (String) -> Unit,
    onJoin: ((String) -> Unit)?,
    empty: @Composable () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        pagingStatus(items, empty)
        items(items.itemCount, key = items.itemKey { it.id }) { index ->
            items[index]?.let { listed ->
                val community = joined[listed.slug] ?: listed
                CommunityRow(
                    community = community,
                    joining = community.slug in joining,
                    onJoin = onJoin?.let { join -> { join(community.slug) } },
                ) { onCommunity(community.slug) }
            }
        }
        pagingFooter(items)
    }
}

@Composable
private fun Empty(text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
private fun CommunityRow(community: Community, joining: Boolean, onJoin: (() -> Unit)?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        CommunityBadge(community.name, 52.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    community.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (community.isPrivate) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                communityFacts(community),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
            )
            if (community.description.isNotBlank()) {
                Text(
                    community.description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Members and those who asked already see that in the line above.
        if (onJoin != null && !community.isMember && !community.isPending) {
            Button(
                onClick = onJoin,
                enabled = !joining,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text(
                    stringResource(if (community.isPrivate) R.string.ask_to_join else R.string.join),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** "Private · 12 members · Member". */
@Composable
internal fun communityFacts(community: Community): String = listOfNotNull(
    stringResource(if (community.isPrivate) R.string.private_community else R.string.public_community),
    pluralStringResource(R.plurals.members, community.memberCount, community.memberCount),
    when {
        community.isMember -> stringResource(R.string.joined)
        community.isPending -> stringResource(R.string.requested)
        else -> null
    },
).joinToString(" · ")

/** A community has no picture: the first letter of its name, on the brand colour, in a rounded square. */
@Composable
internal fun CommunityBadge(name: String, size: Dp) {
    Box(
        contentAlignment = Alignment.Center,
        // Only decoration: the name is always next to it.
        modifier = Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(VyraColors.Action).clearAndSetSemantics { },
    ) {
        Text(
            name.trim().firstOrNull()?.uppercase().orEmpty(),
            color = Color.White,
            style = if (size > 56.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewCommunityScreen(onClose: () -> Unit, onCreated: (String) -> Unit, viewModel: NewCommunityViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.created) { state.created?.let(onCreated) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_community)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) } },
            )
        },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::onName,
                label = { Text(stringResource(R.string.community_name)) },
                singleLine = true,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.slug,
                onValueChange = viewModel::onSlug,
                label = { Text(stringResource(R.string.community_address)) },
                supportingText = { Text(stringResource(R.string.community_address_hint)) },
                singleLine = true,
                enabled = !state.saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            DetailsFields(
                description = state.description,
                rules = state.rules,
                topics = state.topics,
                isPrivate = state.isPrivate,
                enabled = !state.saving,
                onDescription = viewModel::onDescription,
                onRules = viewModel::onRules,
                onTopics = viewModel::onTopics,
                onPrivate = viewModel::onPrivate,
            )
            state.error?.let { ErrorMessage(it.reason()) }
            VyraButton(
                text = stringResource(R.string.create_community),
                onClick = viewModel::save,
                enabled = state.canSave,
                loading = state.saving,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** What a new community and one being edited both ask about. */
@Composable
internal fun DetailsFields(
    description: String,
    rules: String,
    topics: String,
    isPrivate: Boolean,
    enabled: Boolean,
    onDescription: (String) -> Unit,
    onRules: (String) -> Unit,
    onTopics: (String) -> Unit,
    onPrivate: (Boolean) -> Unit,
) {
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
    OutlinedTextField(
        value = description,
        onValueChange = onDescription,
        label = { Text(stringResource(R.string.community_about)) },
        minLines = 2,
        enabled = enabled,
        keyboardOptions = sentences,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = rules,
        onValueChange = onRules,
        label = { Text(stringResource(R.string.community_rules)) },
        minLines = 3,
        enabled = enabled,
        keyboardOptions = sentences,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = topics,
        onValueChange = onTopics,
        label = { Text(stringResource(R.string.community_topics)) },
        supportingText = { Text(stringResource(R.string.community_topics_hint, MAX_TOPICS)) },
        isError = topicsOf(topics).size > MAX_TOPICS,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    val privateText = stringResource(if (isPrivate) R.string.private_on else R.string.private_off)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(isPrivate, enabled = enabled, role = Role.Switch, onValueChange = onPrivate)
            .semantics { stateDescription = privateText },
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.private_community), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.private_community_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = isPrivate, onCheckedChange = null)
    }
}
