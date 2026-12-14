package com.vyra.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Post
import com.vyra.core.data.PostToolsRepository
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** Posts that look like this one, from its photo or a video's still. */
@Serializable
data class SimilarRoute(val postId: String)

data class SimilarState(val posts: List<Post>? = null, val error: AppError? = null)

@HiltViewModel
class SimilarViewModel(private val route: SimilarRoute, private val tools: PostToolsRepository) : ViewModel() {

    @Inject constructor(handle: SavedStateHandle, tools: PostToolsRepository) : this(handle.toRoute<SimilarRoute>(), tools)

    private val _state = MutableStateFlow(SimilarState())
    val state: StateFlow<SimilarState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = SimilarState()
        viewModelScope.launch {
            _state.value = when (val result = tools.similar(route.postId)) {
                is Outcome.Success -> SimilarState(posts = result.data)
                is Outcome.Failure -> SimilarState(error = result.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarScreen(onBack: () -> Unit, onPost: (String) -> Unit, viewModel: SimilarViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.similar_title)) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        val posts = state.posts
        val error = state.error
        val modifier = Modifier.fillMaxSize().padding(padding)
        when {
            error != null -> ScreenMessage(stringResource(R.string.similar_failed), error.text(), modifier, viewModel::load)
            posts == null -> LoadingRow(modifier)
            posts.isEmpty() ->
                ScreenMessage(stringResource(R.string.similar_none_title), stringResource(R.string.similar_none_body), modifier)
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = modifier,
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.similar_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(posts, key = { it.id }) { post -> Tile(post) { onPost(post.id) } }
            }
        }
    }
}

@Composable
private fun Tile(post: Post, onClick: () -> Unit) {
    val media = post.media.firstOrNull()
    val label = media?.altText?.ifBlank { null } ?: post.caption.ifBlank { null }
        ?: stringResource(R.string.similar_post_by, post.author.username)
    Box(
        Modifier
            .aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClickLabel = null, onClick = onClick),
    ) {
        if (media?.imageUrl != null) {
            RemoteImage(media.imageUrl, label, Modifier.fillMaxSize())
            if (media.isVideo) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        } else {
            Text(
                post.caption,
                style = MaterialTheme.typography.bodySmall,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}
