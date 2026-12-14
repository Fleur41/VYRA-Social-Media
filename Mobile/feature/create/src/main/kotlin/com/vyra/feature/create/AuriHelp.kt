package com.vyra.feature.create

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AuriRepository
import com.vyra.core.data.AuriTools
import com.vyra.core.data.CaptionSuggestions
import com.vyra.core.data.CaptionTone
import com.vyra.core.data.PostIdea
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuriHelpState(
    /** AURI is on for this person: the server has AI, and they're old enough and haven't turned it off. */
    val available: Boolean = false,
    val loading: Boolean = false,
    val captions: CaptionSuggestions? = null,
    val ideas: List<PostIdea>? = null,
    val error: AppError? = null,
)

@HiltViewModel
class AuriHelpViewModel @Inject constructor(
    auri: AuriRepository,
    private val tools: AuriTools,
) : ViewModel() {
    private val _state = MutableStateFlow(AuriHelpState())
    val state: StateFlow<AuriHelpState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val status = (auri.status() as? Outcome.Success)?.data
            _state.update { it.copy(available = status != null && status.isAvailable && status.isEnabled) }
        }
    }

    fun captions(description: String, tone: CaptionTone) {
        if (description.isBlank()) return
        ask { tools.captions(description, tone).also { r -> if (r is Outcome.Success) _state.update { it.copy(captions = r.data) } } }
    }

    fun ideas(topic: String, days: Int) {
        if (topic.isBlank()) return
        ask { tools.ideas(topic, days).also { r -> if (r is Outcome.Success) _state.update { it.copy(ideas = r.data) } } }
    }

    /** A sheet opens fresh. */
    fun clear() {
        job?.cancel()
        _state.update { AuriHelpState(available = it.available) }
    }

    private fun ask(request: suspend () -> Outcome<*>) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val result = request()
            _state.update { it.copy(loading = false, error = (result as? Outcome.Failure)?.error) }
        }
    }
}

/** "Write a caption" and "Post ideas" under a caption box, when AURI is on. [onCaption] replaces the caption. */
@Composable
internal fun AuriCaptionHelp(caption: String, enabled: Boolean, onCaption: (String) -> Unit, viewModel: AuriHelpViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.available) return
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AuriChip(R.string.auri_write_caption, Icons.Outlined.AutoAwesome, enabled) {
            viewModel.clear()
            open = CAPTIONS
        }
        AuriChip(R.string.auri_post_ideas, Icons.Outlined.Lightbulb, enabled) {
            viewModel.clear()
            open = IDEAS
        }
    }
    val close = { open = null }
    when (open) {
        CAPTIONS -> CaptionSheet(caption, state, viewModel, onUse = { onCaption(it); close() }, onDismiss = close)
        IDEAS -> IdeasSheet(state, viewModel, onUse = { onCaption(it); close() }, onDismiss = close)
    }
}

private const val CAPTIONS = "captions"
private const val IDEAS = "ideas"

@Composable
private fun AuriChip(@StringRes label: Int, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CaptionSheet(
    caption: String,
    state: AuriHelpState,
    viewModel: AuriHelpViewModel,
    onUse: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var about by rememberSaveable { mutableStateOf(caption) }
    var tone by rememberSaveable { mutableStateOf(CaptionTone.FRIENDLY) }
    // Hashtags to add to the chosen caption; all of them unless taken off.
    var dropped by remember(state.captions) { mutableStateOf(emptySet<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(),
        ) {
            item { Text(stringResource(R.string.auri_write_caption), style = MaterialTheme.typography.titleLarge) }
            item { TextBox(about, { about = it.take(MAX_ASK) }, R.string.auri_caption_about, !state.loading, R.string.auri_caption_about_hint) }
            item {
                Chips(CaptionTone.entries, tone, !state.loading, { stringResource(it.label) }) { tone = it }
            }
            item {
                VyraButton(
                    text = stringResource(if (state.captions == null) R.string.auri_write_captions else R.string.auri_write_again),
                    onClick = { viewModel.captions(about, tone) },
                    enabled = about.isNotBlank() && !state.loading,
                    loading = state.loading,
                )
            }
            state.error?.let { item { ErrorMessage(it.text()) } }
            state.captions?.let { found ->
                if (found.hashtags.isNotEmpty()) {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            found.hashtags.forEach { tag ->
                                FilterChip(
                                    selected = tag !in dropped,
                                    onClick = { dropped = if (tag in dropped) dropped - tag else dropped + tag },
                                    label = { Text("#$tag") },
                                )
                            }
                        }
                    }
                }
                item { Text(stringResource(R.string.auri_tap_to_use), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(found.captions) { suggestion ->
                    val tags = found.hashtags.filter { it !in dropped }
                    Suggestion(onClick = { onUse(withTags(suggestion, tags)) }) { Text(suggestion) }
                }
            }
            item { AuriNote() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IdeasSheet(state: AuriHelpState, viewModel: AuriHelpViewModel, onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var topic by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf(7) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(),
        ) {
            item { Text(stringResource(R.string.auri_post_ideas), style = MaterialTheme.typography.titleLarge) }
            item { TextBox(topic, { topic = it.take(MAX_TOPIC) }, R.string.auri_ideas_topic, !state.loading, R.string.auri_ideas_topic_hint) }
            item {
                Chips(listOf(3, 7, 14), days, !state.loading, { pluralStringResource(R.plurals.auri_days, it, it) }) { days = it }
            }
            item {
                VyraButton(
                    text = stringResource(if (state.ideas == null) R.string.auri_get_ideas else R.string.auri_write_again),
                    onClick = { viewModel.ideas(topic, days) },
                    enabled = topic.isNotBlank() && !state.loading,
                    loading = state.loading,
                )
            }
            state.error?.let { item { ErrorMessage(it.text()) } }
            state.ideas?.let { ideas ->
                if (ideas.isNotEmpty()) {
                    item { Text(stringResource(R.string.auri_idea_tap), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(ideas) { idea ->
                    Suggestion(onClick = { onUse(idea.title) }) {
                        Text(
                            listOf(stringResource(R.string.auri_day, idea.day), idea.format).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(idea.title, style = MaterialTheme.typography.titleSmall)
                        Text(idea.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { AuriNote() }
        }
    }
}

@Composable
private fun Suggestion(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
private fun AuriNote() {
    Text(
        stringResource(R.string.auri_check_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 16.dp),
    )
}

/** The caption, then the hashtags on their own line. */
internal fun withTags(caption: String, tags: List<String>): String =
    if (tags.isEmpty()) caption else caption.trimEnd() + "\n\n" + tags.joinToString(" ") { "#$it" }

private const val MAX_ASK = 1000
private const val MAX_TOPIC = 300

private val CaptionTone.label
    get() = when (this) {
        CaptionTone.FRIENDLY -> R.string.tone_friendly
        CaptionTone.PROFESSIONAL -> R.string.tone_professional
        CaptionTone.FUNNY -> R.string.tone_funny
        CaptionTone.INSPIRING -> R.string.tone_inspiring
        CaptionTone.MINIMAL -> R.string.tone_minimal
    }
