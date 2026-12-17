package com.vyra.feature.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.Enrollment
import com.vyra.core.data.EnrollmentChange
import com.vyra.core.data.EnrollmentStatus
import com.vyra.core.data.MissionStep
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow

/** A mission anyone can start: what it's for, its steps and its reward. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionScreen(
    onBack: () -> Unit,
    onStarted: (String) -> Unit,
    viewModel: MissionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ongoing by viewModel.ongoing.collectAsStateWithLifecycle()
    LaunchedEffect(state.started) {
        state.started?.let {
            viewModel.onOpened()
            onStarted(it)
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(onBack) }) },
        bottomBar = {
            state.mission?.let {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    state.joinError?.let { error -> ErrorMessage(error.text(), Modifier.padding(bottom = 8.dp)) }
                    val current = ongoing
                    if (current != null) {
                        VyraButton(stringResource(R.string.continue_mission), onClick = { onStarted(current.id) })
                    } else {
                        VyraButton(stringResource(R.string.start_mission), onClick = viewModel::join, loading = state.joining)
                    }
                }
            }
        },
    ) { padding ->
        val mission = state.mission
        when {
            mission != null -> Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(missionFacts(mission.summary), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(mission.summary.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(mission.summary.summary, style = MaterialTheme.typography.bodyLarge)
                    Heading(stringResource(R.string.goal), inset = false)
                    Text(mission.goal, style = MaterialTheme.typography.bodyMedium)
                    if (mission.summary.rewardBadge.isNotBlank()) Reward(mission.summary.rewardBadge, mission.summary.rewardPoints)
                }
                Heading(stringResource(R.string.steps))
                mission.steps.forEachIndexed { index, step ->
                    StepRow(index + 1, step, done = false, count = 0, onDone = null)
                }
            }
            state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.mission_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            else -> LoadingRow(Modifier.padding(padding))
        }
    }
}

/** Someone's own mission: progress, steps to do, and pausing or stopping it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnrollmentScreen(
    onBack: () -> Unit,
    onMission: (String) -> Unit,
    viewModel: EnrollmentViewModel = hiltViewModel(),
) {
    val enrollment by viewModel.enrollment.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var stopping by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        val current = enrollment
        when {
            current != null -> Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).navigationBarsPadding(),
            ) {
                Summary(current, onMission)
                state.error?.let { ErrorMessage(it.text(), Modifier.padding(horizontal = 16.dp)) }
                Heading(stringResource(R.string.steps))
                current.steps.forEachIndexed { index, progress ->
                    val canMark = current.status == EnrollmentStatus.ACTIVE && !progress.step.isAutomatic && !progress.isDone
                    StepRow(
                        number = index + 1,
                        step = progress.step,
                        done = progress.isDone,
                        count = progress.count,
                        onDone = if (canMark && !state.busy) ({ viewModel.completeStep(progress.step.id) }) else null,
                    )
                }
                if (current.isOngoing) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.reminders)) },
                        supportingContent = { Text(stringResource(R.string.reminders_body)) },
                        trailingContent = {
                            Switch(
                                checked = current.remindersEnabled,
                                onCheckedChange = null,
                                enabled = !state.busy,
                            )
                        },
                        modifier = Modifier
                            .clickable(enabled = !state.busy, role = Role.Switch) {
                                viewModel.setReminders(!current.remindersEnabled)
                            }
                            .semantics {
                                toggleableState = ToggleableState(current.remindersEnabled)
                            },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(16.dp),
                    ) {
                        val paused = current.status == EnrollmentStatus.PAUSED
                        // Grey pill buttons as on Instagram; stopping in red.
                        FilledTonalButton(
                            onClick = { viewModel.change(if (paused) EnrollmentChange.RESUME else EnrollmentChange.PAUSE) },
                            enabled = !state.busy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(if (paused) R.string.resume else R.string.pause), fontWeight = FontWeight.SemiBold) }
                        FilledTonalButton(
                            onClick = { stopping = true },
                            enabled = !state.busy,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.stop_mission), fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.mission_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            else -> LoadingRow(Modifier.padding(padding))
        }
    }
    if (stopping) {
        AlertDialog(
            onDismissRequest = { stopping = false },
            title = { Text(stringResource(R.string.stop_mission_title)) },
            text = { Text(stringResource(R.string.stop_mission_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        stopping = false
                        viewModel.change(EnrollmentChange.CANCEL)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.stop_mission)) }
            },
            dismissButton = { TextButton(onClick = { stopping = false }) { Text(stringResource(R.string.keep_going)) } },
        )
    }
}

@Composable
private fun Summary(enrollment: Enrollment, onMission: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(statusText(enrollment), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            enrollment.mission.title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { onMission(enrollment.mission.slug) },
        )
        Progress(enrollment.percent)
        Text(
            pluralStringResource(R.plurals.steps_done, enrollment.steps.size, enrollment.doneSteps, enrollment.steps.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (enrollment.status == EnrollmentStatus.COMPLETED) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.completed_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        pluralStringResource(R.plurals.completed_body, enrollment.mission.rewardPoints, enrollment.mission.rewardBadge, enrollment.mission.rewardPoints),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else if (enrollment.mission.rewardBadge.isNotBlank()) {
            Reward(enrollment.mission.rewardBadge, enrollment.mission.rewardPoints)
        }
    }
}

@Composable
private fun Reward(badge: String, points: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.reward, badge, pluralStringResource(R.plurals.points, points, points)),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun StepRow(number: Int, step: MissionStep, done: Boolean, count: Int, onDone: (() -> Unit)?) {
    val uri = LocalUriHandler.current
    val doneText = stringResource(R.string.step_done)
    val todoText = stringResource(R.string.step_todo)
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // The step's number in a ring, filled green with a tick once it's done.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .then(
                    if (done) {
                        Modifier.background(VyraColors.Success, CircleShape)
                    } else {
                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    },
                )
                .semantics { contentDescription = if (done) doneText else todoText },
        ) {
            if (done) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            } else {
                Text("$number", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(step.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (step.description.isNotBlank()) {
                Text(step.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (step.isAutomatic) {
                val progress = if (step.target > 1) " (" + stringResource(R.string.count_of, count.coerceAtMost(step.target), step.target) + ")" else ""
                Text(
                    stringResource(R.string.step_automatic) + progress,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            step.resources.forEach { resource ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.clickable(role = Role.Button) { runCatching { uri.openUri(resource.url) } },
                ) {
                    Text(resource.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, Modifier.size(16.dp))
                }
            }
            if (onDone != null) {
                FilledTonalButton(onClick = onDone, shape = RoundedCornerShape(10.dp)) {
                    Text(stringResource(R.string.mark_done), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** On AURI's first screen: the mission to carry on with, or a way to find one. */
@Composable
fun MissionCard(onOpen: (String?) -> Unit, viewModel: MissionCardViewModel = hiltViewModel()) {
    val current by viewModel.current.collectAsStateWithLifecycle()
    val mission = current
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .brand()
            .clickable { onOpen(mission?.id) }
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.card_title), style = MaterialTheme.typography.titleMedium, color = Color.White)
                Text(
                    mission?.mission?.title ?: stringResource(R.string.card_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
            Icon(
                if (mission == null) Icons.Outlined.AutoAwesome else Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = Color.White,
            )
        }
        if (mission != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // On the brand colour, so in white.
                Progress(mission.percent, Modifier.weight(1f), color = Color.White, track = Color.White.copy(alpha = 0.3f))
                Text(
                    stringResource(R.string.count_of, mission.doneSteps, mission.steps.size),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        } else {
            Text(stringResource(R.string.card_start), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}
