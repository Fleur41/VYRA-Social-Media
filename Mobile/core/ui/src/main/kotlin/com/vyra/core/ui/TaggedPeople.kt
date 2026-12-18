package com.vyra.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostTag
import com.vyra.core.data.TagRepository
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TaggedState(
    val busy: Boolean = false,
    /** Posts this person took themselves off here; their cached copies may still show the tag for a moment. */
    val removedFrom: Set<String> = emptySet(),
    val error: AppError? = null,
)

@HiltViewModel
class TaggedViewModel @Inject constructor(
    private val tags: TagRepository,
    private val posts: PostRepository,
    accounts: AccountRepository,
) : ViewModel() {
    val myId: StateFlow<String?> = accounts.account.map { it?.id }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(TaggedState())
    val state: StateFlow<TaggedState> = _state.asStateFlow()

    fun removeMe(postId: String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = (tags.remove(postId) as? Outcome.Failure)?.error
            // Not found: the author took the tag away first.
            val gone = error == null || (error as? AppError.Api)?.status == 404
            _state.update {
                if (gone) it.copy(busy = false, removedFrom = it.removedFrom + postId) else it.copy(busy = false, error = error)
            }
            if (gone) posts.refresh(postId)
        }
    }

    fun onClosed() = _state.update { it.copy(error = null) }
}

/** Names people tagged where there's no photo to put them on: "With amina and 2 others". */
@Composable
fun TaggedWith(
    tags: List<PostTag>,
    color: Color,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
    onClick: () -> Unit,
) {
    val first = tags.first().user.username
    val others = tags.size - 1
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.clickable(role = Role.Button, onClick = onClick).padding(padding),
    ) {
        Icon(Icons.Filled.Person, contentDescription = null, Modifier.size(18.dp), tint = color)
        Text(
            if (others > 0) pluralStringResource(R.plurals.tagged_with_others, others, first, others) else stringResource(R.string.tagged_with, first),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Everyone tagged in a post; your own row can take you off it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaggedPeopleSheet(post: Post, onUser: (String) -> Unit, onDismiss: () -> Unit, viewModel: TaggedViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val myId by viewModel.myId.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    val close = {
        viewModel.onClosed()
        onDismiss()
    }
    // Always fully open: when your row goes, a half-open step would use up the first press of Back.
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.tagged_people),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            state.error?.let { ErrorMessage(it.text(), Modifier.padding(horizontal = 16.dp)) }
            post.tags.filterNot { it.user.id == myId && post.id in state.removedFrom }.forEach { tag ->
                PersonRow(
                    tag.user,
                    onClick = {
                        close()
                        onUser(tag.user.username)
                    },
                ) {
                    if (tag.user.id == myId) {
                        TextButton(onClick = { confirming = true }, enabled = !state.busy) { Text(stringResource(R.string.tagged_remove_me)) }
                    }
                }
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.tagged_remove_question)) },
            text = { Text(stringResource(R.string.tagged_remove_body, post.author.username)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.removeMe(post.id)
                    },
                ) { Text(stringResource(R.string.tagged_remove_me), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
