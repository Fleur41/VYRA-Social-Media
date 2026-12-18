package com.vyra.feature.create

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.TagRepository
import com.vyra.core.data.User
import com.vyra.core.designsystem.BackButton
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.PhotoTags
import com.vyra.core.ui.PlacedTag
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.photoRect
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject

/** [people] is null until there's an answer for what was typed. */
data class TagSearchState(val searching: Boolean = false, val people: List<User>? = null, val error: AppError? = null)

/** Finds people this person may tag. The server leaves out anyone who doesn't allow it. */
@HiltViewModel
class TagSearchViewModel @Inject constructor(private val tags: TagRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val retries = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TagSearchState> = combine(_query, retries) { query, _ -> query.trim() }
        .transformLatest { query ->
            if (query.isEmpty()) {
                emit(TagSearchState())
                return@transformLatest
            }
            emit(TagSearchState(searching = true))
            // Not for every letter.
            delay(TYPING_PAUSE)
            emit(
                when (val result = tags.suggest(query)) {
                    is Outcome.Success -> TagSearchState(people = result.data)
                    is Outcome.Failure -> TagSearchState(error = result.error)
                },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TagSearchState())

    fun onQuery(value: String) {
        _query.value = value
    }

    fun retry() {
        retries.value++
    }

    private companion object {
        const val TYPING_PAUSE = 300L
    }
}

/**
 * Tagging, as on Instagram: a tap on a photo asks who it is, and their name stays there. The button under it tags
 * someone in the whole post, for posts without a photo and for anyone who can't point at one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagPeopleScreen(
    photos: List<Photo>,
    tags: List<TaggedPerson>,
    onTag: (TaggedPerson) -> Unit,
    onUntag: (String) -> Unit,
    onDone: () -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    // Where the next person goes; no photo means the whole post.
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var x by rememberSaveable { mutableFloatStateOf(0f) }
    var y by rememberSaveable { mutableFloatStateOf(0f) }
    val full = tags.size >= CreateViewModel.MAX_TAGS
    BackHandler(onBack = onDone)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tag_people), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onDone) },
                actions = { TextButton(onClick = onDone) { Text(stringResource(R.string.done)) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (photos.isNotEmpty()) {
                item(key = "photos") {
                    Photos(photos, tags, enabled = !full, onUntag) { uri, tapX, tapY ->
                        photo = uri
                        x = tapX
                        y = tapY
                        asking = true
                    }
                }
            }
            item(key = "hint") {
                Text(
                    when {
                        full -> stringResource(R.string.tag_people_full, CreateViewModel.MAX_TAGS)
                        photos.isEmpty() -> stringResource(R.string.tag_people_note)
                        else -> stringResource(R.string.tag_people_hint) + " " + stringResource(R.string.tag_people_note)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
            items(tags, key = { it.user.id }) { tag ->
                PersonRow(tag.user, onClick = null) {
                    if (tag.isPending) {
                        Text(
                            stringResource(R.string.tag_people_pending),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onUntag(tag.user.id) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.tag_people_remove, tag.user.username))
                    }
                }
            }
            item(key = "add") {
                OptionRow(Icons.Outlined.PersonAddAlt, stringResource(if (photos.isEmpty()) R.string.tag_someone else R.string.tag_people_add), value = null, enabled = !full) {
                    photo = null
                    asking = true
                }
            }
        }
    }
    if (asking) {
        SearchSheet(
            onPick = { user ->
                asking = false
                onTag(if (photo == null) TaggedPerson(user) else TaggedPerson(user, photo, x, y))
            },
            onDismiss = { asking = false },
        )
    }
}

/** Whole photos, not cropped, so any part of them can be tapped. */
@Composable
private fun Photos(
    photos: List<Photo>,
    tags: List<TaggedPerson>,
    enabled: Boolean,
    onUntag: (String) -> Unit,
    onTap: (String, Float, Float) -> Unit,
) {
    val pager = rememberPagerState { photos.size }
    // Known once each photo is loaded; until then a tap has no place on it.
    val ratios = remember { mutableStateMapOf<String, Float>() }
    Box {
        HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(1f), key = { photos[it].uri }) { page ->
            val photo = photos[page]
            val ratio = ratios[photo.uri]
            val placed = tags.filter { it.photo == photo.uri }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(photo.uri, ratio, enabled) {
                        if (ratio == null || !enabled) return@pointerInput
                        detectTapGestures { tap ->
                            val shown = photoRect(Size(size.width.toFloat(), size.height.toFloat()), ratio, fills = false)
                            if (shown.contains(tap)) onTap(photo.uri, (tap.x - shown.left) / shown.width, (tap.y - shown.top) / shown.height)
                        }
                    },
            ) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = photo.altText.ifBlank { null },
                    contentScale = ContentScale.Fit,
                    onSuccess = { ratios[photo.uri] = it.result.image.width.toFloat() / it.result.image.height },
                    modifier = Modifier.fillMaxSize(),
                )
                if (ratio != null) {
                    PhotoTags(
                        placed.map { PlacedTag(it.user.username, it.x ?: 0.5f, it.y ?: 0.5f) },
                        ratio,
                        fills = false,
                        onTag = { name -> placed.find { it.user.username == name }?.let { onUntag(it.user.id) } },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (photos.size > 1) {
            val position = stringResource(R.string.tag_people_photo, pager.currentPage + 1, photos.size)
            Text(
                "${pager.currentPage + 1}/${photos.size}",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clearAndSetSemantics { contentDescription = position },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(onPick: (User) -> Unit, onDismiss: () -> Unit, viewModel: TagSearchViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val close = {
        viewModel.onQuery("")
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.heightIn(min = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQuery,
                placeholder = { Text(stringResource(R.string.tag_people_search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
            )
            val people = state.people
            val error = state.error
            when {
                state.searching -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(16.dp).size(24.dp), strokeWidth = 2.dp)
                error != null -> RetryRow(error, viewModel::retry)
                people == null -> Unit
                people.isEmpty() -> Text(
                    stringResource(R.string.tag_people_nobody),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                else -> LazyColumn {
                    items(people, key = { it.id }) { user ->
                        PersonRow(
                            user,
                            onClick = {
                                viewModel.onQuery("")
                                onPick(user)
                            },
                        )
                    }
                }
            }
        }
    }
}
