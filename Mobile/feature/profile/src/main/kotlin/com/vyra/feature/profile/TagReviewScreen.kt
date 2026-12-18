package com.vyra.feature.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PendingTag
import com.vyra.core.data.TagRepository
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.shortTime
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object TagReviewRoute

data class TagReviewState(
    /** Tags answered here, by id, over what the list said. */
    val gone: Set<String> = emptySet(),
    /** Tags with a button waiting for the server. */
    val busy: Set<String> = emptySet(),
    val error: AppError? = null,
)

/** Tags that nobody else sees until the person approves them. */
@HiltViewModel
class TagReviewViewModel @Inject constructor(private val repository: TagRepository) : ViewModel() {
    val tags = repository.pending().cachedIn(viewModelScope)

    private val _state = MutableStateFlow(TagReviewState())
    val state: StateFlow<TagReviewState> = _state.asStateFlow()

    fun approve(id: String, postId: String) = answer(id) { repository.approve(postId) }

    fun remove(id: String, postId: String) = answer(id) { repository.remove(postId) }

    fun errorShown() = _state.update { it.copy(error = null) }

    private fun answer(id: String, action: suspend () -> Outcome<Unit>) {
        if (id in _state.value.busy) return
        _state.update { it.copy(busy = it.busy + id, error = null) }
        viewModelScope.launch {
            val error = (action() as? Outcome.Failure)?.error
            _state.update {
                val state = it.copy(busy = it.busy - id, error = error)
                // Not found: the author took the tag or the post away meanwhile, so there's nothing left to answer.
                if (error == null || (error as? AppError.Api)?.status == 404) state.copy(gone = state.gone + id) else state
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagReviewScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    viewModel: TagReviewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tags = viewModel.tags.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.errorShown()
        }
    }
    // The tag, its post and who tagged: kept as text, so the question survives turning the phone.
    var removing by rememberSaveable { mutableStateOf<List<String>?>(null) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tag_review_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(tags) { NoTags() }
            val loaded = tags.itemSnapshotList.items
            if (loaded.isNotEmpty()) {
                if (loaded.all { it.id in state.gone }) {
                    item(key = "all-gone") { NoTags() }
                } else {
                    item(key = "note") {
                        Text(
                            stringResource(R.string.tag_review_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            items(tags.itemCount, key = tags.itemKey { it.id }) { index ->
                val tag = tags[index] ?: return@items
                if (tag.id in state.gone) return@items
                TagRow(
                    tag,
                    enabled = tag.id !in state.busy,
                    onUser = { onUser(tag.taggedBy.username) },
                    onPost = { onPost(tag.postId) },
                    onApprove = { viewModel.approve(tag.id, tag.postId) },
                    onRemove = { removing = listOf(tag.id, tag.postId, tag.taggedBy.username) },
                )
            }
            pagingFooter(tags)
        }
    }
    removing?.let { (id, postId, username) ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.tag_remove_question)) },
            text = { Text(stringResource(R.string.tag_remove_body, username)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        viewModel.remove(id, postId)
                    },
                ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Who tagged and when, the answers under it, and the post's picture; the row opens the post. */
@Composable
private fun TagRow(
    tag: PendingTag,
    enabled: Boolean,
    onUser: () -> Unit,
    onPost: () -> Unit,
    onApprove: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.tag_see_post), onClick = onPost)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Avatar(tag.taggedBy.avatarUrl, tag.taggedBy.name, 48.dp, Modifier.clip(CircleShape).clickable(onClick = onUser))
        Column(Modifier.weight(1f)) {
            Text(tag.taggedBy.username, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${stringResource(R.string.tag_wants)} · ${shortTime(tag.createdAt)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                SmallButton(stringResource(R.string.tag_approve), primary = true, enabled, onApprove)
                SmallButton(stringResource(R.string.remove), primary = false, enabled, onRemove)
            }
        }
        if (tag.thumbnailUrl != null) {
            RemoteImage(tag.thumbnailUrl, contentDescription = null, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)))
        }
    }
}

@Composable
private fun NoTags() = ScreenMessage(stringResource(R.string.tag_review_empty), stringResource(R.string.tag_review_empty_body))
