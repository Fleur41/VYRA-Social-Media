package com.vyra.feature.posts

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.vyra.core.common.AppError
import com.vyra.core.data.Comment
import com.vyra.core.data.Post
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PostCard
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.ShowErrors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onPost: (String) -> Unit,
    onReportPost: (Post) -> Unit,
    onSendPost: (Post) -> Unit,
    onReportComment: (Comment) -> Unit,
    viewModel: PostViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val controller = viewModel.comments
    val composer by controller.composer.collectAsStateWithLifecycle()
    val me by controller.me.collectAsStateWithLifecycle()
    val threads by controller.threads.collectAsStateWithLifecycle()
    val likes by controller.likes.collectAsStateWithLifecycle()
    val comments = controller.list.collectAsLazyPagingItems()
    val snackbar = remember { SnackbarHostState() }
    val input = remember { FocusRequester() }
    ShowErrors(viewModel.actions, snackbar)
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(composer.replyTo) {
        if (composer.replyTo != null) {
            input.requestFocus()
            // Focus alone doesn't always bring the keyboard up inside a sheet.
            keyboard?.show()
        }
    }

    val post = state.post
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.post)) }, navigationIcon = { BackButton(onBack) })
        },
        bottomBar = {
            if (post?.commentsEnabled == true) {
                Surface {
                    Composer(
                        state = composer,
                        me = me,
                        authorName = post.author.username,
                        controller = controller,
                        focus = input,
                        modifier = Modifier.navigationBarsPadding().imePadding(),
                    )
                }
            }
        },
    ) { padding ->
        val error = state.error
        when {
            post != null -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item(key = "post") {
                    PostCard(
                        post = post,
                        actions = viewModel.actions,
                        onUser = onUser,
                        onComments = { if (post.commentsEnabled) input.requestFocus() },
                        onOpen = null,
                        onReport = onReportPost,
                        onSend = onSendPost,
                    )
                    post.original?.let { original ->
                        TextButton(onClick = { onPost(original.id) }, Modifier.padding(horizontal = 8.dp)) {
                            Text("@${original.author.username}")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                commentItems(
                    items = comments,
                    threads = threads,
                    canReply = post.commentsEnabled,
                    commentsEnabled = post.commentsEnabled,
                    controller = controller,
                    myId = me?.id,
                    likes = likes,
                    onUser = onUser,
                    onReport = onReportComment,
                )
            }
            state.loading -> LoadingRow(Modifier.padding(padding))
            error != null && (error as? AppError.Api)?.status != 404 ->
                RetryRow(error, viewModel::refresh, Modifier.padding(padding))
            else -> ScreenMessage(
                stringResource(R.string.post_gone_title),
                stringResource(R.string.post_gone_body),
                Modifier.padding(padding),
            )
        }
    }
}
