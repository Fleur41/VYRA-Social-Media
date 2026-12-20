package com.vyra.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.vyra.core.data.DayTime
import com.vyra.core.data.TimeReminder
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import java.time.format.TextStyle

private val DAILY_LIMITS = listOf(15, 30, 45, 60, 120, 180)
private val BREAKS = listOf(10, 20, 30, 60)

@Composable
fun TimeSpentScreen(onBack: () -> Unit, viewModel: TimeSpentViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var choosingLimit by rememberSaveable { mutableStateOf(false) }
    var choosingBreaks by rememberSaveable { mutableStateOf(false) }
    val time = state.time
    LifecycleStartEffect(viewModel) {
        viewModel.load()
        onStopOrDispose {}
    }
    SettingsPage(
        stringResource(R.string.time_spent),
        onBack,
        error = state.error.takeIf { time != null },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        when {
            time == null && state.error == null -> LoadingRow(modifier)
            time == null -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> Column(modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.padding(16.dp)) { Intro(stringResource(R.string.time_spent), stringResource(R.string.time_spent_note)) }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Panel {
                        Note(stringResource(R.string.time_average))
                        Text(duration(time.averageSeconds), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        WeekChart(time.days)
                    }
                }
                GroupTitle(R.string.time_manage)
                LinkRow(R.string.time_limit, minutesOrOff(time.limits.daily)) { choosingLimit = true }
                LinkRow(R.string.time_breaks, minutesOrOff(time.limits.breaks)) { choosingBreaks = true }
            }
        }
    }
    if (time == null) return
    if (choosingLimit) {
        MinutesSheet(R.string.time_limit, R.string.time_limit_note, DAILY_LIMITS, time.limits.daily, viewModel::setDailyLimit) {
            choosingLimit = false
        }
    }
    if (choosingBreaks) {
        MinutesSheet(R.string.time_breaks, R.string.time_breaks_note, BREAKS, time.limits.breaks, viewModel::setBreaks) {
            choosingBreaks = false
        }
    }
}

/** One bar a day. The chosen day, today at first, is spelled out above them. */
@Composable
private fun WeekChart(days: List<DayTime>) {
    if (days.isEmpty()) return
    var chosen by rememberSaveable { mutableIntStateOf(days.lastIndex) }
    val locale = LocalConfiguration.current.locales[0]
    val most = days.maxOf { it.seconds }.coerceAtLeast(60)
    val names = days.mapIndexed { index, day ->
        if (index == days.lastIndex) stringResource(R.string.time_today) else day.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    }
    val day = days[chosen.coerceIn(days.indices)]
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(names[chosen.coerceIn(days.indices)], style = MaterialTheme.typography.bodyMedium)
        Text(duration(day.seconds), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        days.forEachIndexed { index, each ->
            val label = "${names[index]}, ${duration(each.seconds)}"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .selectable(index == chosen, onClick = { chosen = index })
                    .semantics { contentDescription = label },
            ) {
                Box(Modifier.height(120.dp), contentAlignment = Alignment.BottomCenter) {
                    if (each.seconds > 0) {
                        Box(
                            Modifier
                                .width(20.dp)
                                // A day with little time still shows.
                                .fillMaxHeight((each.seconds.toFloat() / most).coerceAtLeast(0.03f))
                                .alpha(if (index == chosen) 1f else 0.45f)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    each.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (index == chosen) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (index == chosen) FontWeight.Bold else null,
                    maxLines = 1,
                    modifier = Modifier.padding(vertical = 8.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinutesSheet(title: Int, note: Int, choices: List<Int>, selected: Int?, onSelect: (Int?) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup().padding(bottom = 24.dp)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            Note(stringResource(note), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
            // Something else may have been chosen outside this app.
            (listOf(null) + (choices + listOfNotNull(selected)).distinct().sorted()).forEach { minutes ->
                RadioRow(minutesOrOff(minutes), selected == minutes) {
                    onSelect(minutes)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun minutesOrOff(minutes: Int?) = if (minutes == null) stringResource(R.string.time_off) else duration(minutes * 60)

@Composable
private fun duration(seconds: Int): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return when {
        seconds in 1..59 -> stringResource(R.string.time_under_minute)
        hours == 0 -> stringResource(R.string.time_minutes, minutes)
        minutes == 0 -> stringResource(R.string.time_hours, hours)
        else -> stringResource(R.string.time_hours_minutes, hours, minutes)
    }
}

/** Counts the time while the app is on screen, and speaks up when it's time, except while [busy]. */
@Composable
fun TimeReminders(busy: Boolean, onSettings: () -> Unit, viewModel: TimeRemindersViewModel = hiltViewModel()) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.count() } }
    val reminder = viewModel.reminder.collectAsStateWithLifecycle().value
    if (reminder == null || busy) return
    val isLimit = reminder is TimeReminder.DailyLimit
    AlertDialog(
        onDismissRequest = viewModel::dismiss,
        title = { Text(stringResource(if (isLimit) R.string.time_limit_reached else R.string.time_break_due)) },
        text = {
            val body = if (isLimit) R.string.time_limit_reached_body else R.string.time_break_due_body
            Text(stringResource(body, duration(reminder.minutes * 60)))
        },
        confirmButton = { TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.time_ok)) } },
        dismissButton = {
            TextButton(
                onClick = {
                    viewModel.dismiss()
                    onSettings()
                },
            ) { Text(stringResource(R.string.time_change)) }
        },
    )
}
