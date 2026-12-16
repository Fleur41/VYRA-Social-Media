package com.vyra.feature.posts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.data.Comment
import kotlinx.coroutines.launch

/**
 * A post's comments in a sheet that slides up over the feed or the reel, as on Instagram. Opening someone or
 * reporting closes it first, so the next screen isn't hidden behind it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    postId: String,
    onDismiss: () -> Unit,
    onUser: (String) -> Unit,
    onReport: (Comment) -> Unit,
) {
    val viewModel = hiltViewModel<CommentsViewModel, CommentsViewModel.Factory>(key = "comments:$postId") {
        it.create(postId)
    }
    val controller = viewModel.comments
    val post by viewModel.post.collectAsStateWithLifecycle()
    val composer by controller.composer.collectAsStateWithLifecycle()
    val me by controller.me.collectAsStateWithLifecycle()
    val threads by controller.threads.collectAsStateWithLifecycle()
    val likes by controller.likes.collectAsStateWithLifecycle()
    val items = controller.list.collectAsLazyPagingItems()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val input = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(composer.replyTo) {
        if (composer.replyTo != null) {
            input.requestFocus()
            // Focus alone doesn't always bring the keyboard up inside a sheet.
            keyboard?.show()
        }
    }
    val close = { then: () -> Unit ->
        scope.launch { sheet.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxHeight(0.9f).imePadding()) {
            Text(
                stringResource(R.string.comments),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 12.dp)
                    .semantics { heading() },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val enabled = post?.commentsEnabled ?: true
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                commentItems(
                    items = items,
                    threads = threads,
                    canReply = enabled,
                    commentsEnabled = enabled,
                    controller = controller,
                    myId = me?.id,
                    likes = likes,
                    onUser = { username -> close { onUser(username) } },
                    onReport = { comment -> close { onReport(comment) } },
                )
            }
            if (enabled) {
                Composer(
                    state = composer,
                    me = me,
                    authorName = post?.author?.username,
                    controller = controller,
                    focus = input,
                    modifier = Modifier.navigationBarsPadding(),
                )
            }
        }
    }
}
