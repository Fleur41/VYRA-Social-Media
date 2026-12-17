package com.vyra.feature.auri

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.AuriStatus
import com.vyra.core.data.Destination
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class Sheet { HISTORY, SETTINGS, ABOUT }

/** The AURI tab: a conversation with VYRA's AI companion, which prepares drafts that only happen once confirmed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuriScreen(
    onOpen: (Destination) -> Unit,
    onMissions: () -> Unit,
    missionCard: @Composable () -> Unit,
    viewModel: AuriViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val name by viewModel.name.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    val noticeText = when (state.notice) {
        AuriNotice.REPORTED -> stringResource(R.string.reported)
        AuriNotice.HISTORY_DELETED -> stringResource(R.string.history_deleted)
        null -> null
    }
    LaunchedEffect(noticeText) {
        if (noticeText != null) {
            snackbar.showSnackbar(noticeText)
            viewModel.dismissNotice()
        }
    }
    val status = state.status
    val usable = status != null && status.isAvailable && status.isEnabled
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopBar(
                status = status,
                usable = usable,
                onNew = viewModel::newConversation,
                onMissions = onMissions,
                onSheet = { sheet = it },
            )
        },
        bottomBar = { if (usable) Composer(state, viewModel) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                status == null && state.statusError != null -> ScreenMessage(
                    title = stringResource(R.string.auri_failed),
                    body = state.statusError!!.text(),
                    onRetry = viewModel::start,
                )
                status == null -> LoadingRow()
                !status.isAvailable -> ScreenMessage(
                    title = stringResource(R.string.unavailable_title),
                    body = stringResource(R.string.unavailable_body),
                    onRetry = viewModel::start,
                )
                status.isAgeRestricted -> ScreenMessage(
                    title = stringResource(R.string.age_title),
                    body = stringResource(R.string.age_body),
                )
                !status.isEnabled -> TurnedOff(onTurnOn = { viewModel.updateSettings(enabled = true) })
                state.messages.isEmpty() && state.loading -> LoadingRow()
                state.messages.isEmpty() -> Welcome(name, missionCard, onSuggestion = viewModel::send)
                else -> Messages(state, viewModel, onOpen)
            }
        }
    }
    when (sheet) {
        Sheet.HISTORY -> HistorySheet(viewModel, state.sessionId, onDismiss = { sheet = null })
        Sheet.SETTINGS -> SettingsSheet(viewModel, onDismiss = { sheet = null })
        Sheet.ABOUT -> AboutSheet(viewModel, status, onDismiss = { sheet = null })
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    status: AuriStatus?,
    usable: Boolean,
    onNew: () -> Unit,
    onMissions: () -> Unit,
    onSheet: (Sheet) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.auri), fontWeight = FontWeight.Bold)
                // Always visible: whether a real AI answers, and what it knows.
                if (status != null && status.isAvailable) AiChip(status.isDemo) { onSheet(Sheet.ABOUT) }
            }
        },
        actions = {
            if (usable) {
                IconButton(onClick = onNew) { Icon(Icons.Outlined.AddComment, stringResource(R.string.new_conversation)) }
            }
            IconButton(onClick = onMissions) { Icon(Icons.Outlined.EmojiEvents, stringResource(R.string.missions)) }
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (usable) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history)) },
                        leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null) },
                        onClick = {
                            menu = false
                            onSheet(Sheet.HISTORY)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.about_title)) },
                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    onClick = {
                        menu = false
                        onSheet(Sheet.ABOUT)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.auri_settings)) },
                    leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                    onClick = {
                        menu = false
                        onSheet(Sheet.SETTINGS)
                    },
                )
            }
        },
    )
}

@Composable
private fun AiChip(isDemo: Boolean, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = CircleShape,
        modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
    ) {
        Text(
            stringResource(if (isDemo) R.string.chip_demo else R.string.chip_ai),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun TurnedOff(onTurnOn: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) {
        Orb(64)
        Text(stringResource(R.string.off_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.off_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        VyraButton(stringResource(R.string.turn_on_auri), onClick = onTurnOn)
    }
}

/** AURI's mark from the design: a glowing violet sphere. Decorative. */
@Composable
internal fun Orb(size: Int) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(Color(0xFF8FB4FF), Color(0xFF6C3AF3), Color(0xFF151434))))
            .border(1.dp, Color(0x668FB4FF), CircleShape),
    ) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size((size / 2.5).dp))
    }
}

@Composable
private fun Welcome(name: String, missionCard: @Composable () -> Unit, onSuggestion: (String) -> Unit) {
    val suggestions = listOf(
        R.string.suggest_trending,
        R.string.suggest_caption,
        R.string.suggest_plan,
        R.string.suggest_mission,
        R.string.suggest_about,
    ).map { stringResource(it) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Orb(112)
        Text(
            if (name.isEmpty()) stringResource(R.string.hello) else stringResource(R.string.hello_name, name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        suggestions.forEach { suggestion ->
            // Rounded cards with an arrow, like Instagram's suggested prompts.
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { onSuggestion(suggestion) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(suggestion, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        missionCard()
    }
}

@Composable
private fun Composer(state: AuriState, viewModel: AuriViewModel) {
    val status = state.status ?: return
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.imePadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (status.requestsLeft <= 0) {
                val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(status.resetsAt)
                Text(
                    pluralStringResource(R.plurals.limit_reached, status.requestsLimit, status.requestsLimit, time),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            // One rounded pill holding the words and the send button, as in Instagram messages.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(26.dp))
                    .padding(start = 6.dp, end = 6.dp),
            ) {
                Orb(36)
                val hint = stringResource(R.string.ask_anything)
                val enabled = status.requestsLeft > 0
                BasicTextField(
                    value = state.input,
                    onValueChange = viewModel::onInput,
                    enabled = enabled,
                    maxLines = 5,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 14.dp).semantics { contentDescription = hint },
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (state.input.isEmpty()) {
                                Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            field()
                        }
                    },
                )
                if (state.writing) {
                    FilledIconButton(onClick = viewModel::stop) { Icon(Icons.Filled.Stop, stringResource(R.string.stop)) }
                } else {
                    FilledIconButton(
                        onClick = { viewModel.send() },
                        enabled = state.canSend,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = VyraColors.Violet, contentColor = Color.White),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send)) }
                }
            }
            Text(
                stringResource(R.string.disclaimer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}
