package com.vyra.feature.opportunities

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.LocationType
import com.vyra.core.data.MAX_TOPICS
import com.vyra.core.data.OpportunityKind
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.reason
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewOpportunityScreen(onClose: () -> Unit, onSaved: (String) -> Unit, viewModel: NewOpportunityViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) { state.saved?.let(onSaved) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    val leave = { if (state.isChanged) discarding = true else onClose() }
    BackHandler(enabled = viewModel.isEditing) { if (!state.saving) leave() }
    var picking by rememberSaveable { mutableStateOf<Picking?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (viewModel.isEditing) R.string.edit_listing else R.string.new_listing), fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = leave, enabled = !state.saving) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) } },
            )
        },
    ) { padding ->
        if (state.loading) {
            LoadingRow(Modifier.padding(padding))
            return@Scaffold
        }
        state.loadError?.let {
            ScreenMessage(stringResource(R.string.listing_failed), it.text(), onRetry = viewModel::load, modifier = Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Text(stringResource(R.string.no_jobs_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Heading(R.string.what_kind)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                OpportunityKind.entries.forEach { kind ->
                    FilterChip(selected = state.kind == kind, onClick = { viewModel.onKind(kind) }, label = { Text(stringResource(kind.label)) })
                }
            }
            Field(state.title, viewModel::onTitle, R.string.listing_title, state.saving, singleLine = true)
            Field(state.description, viewModel::onDescription, R.string.listing_description, state.saving, minLines = 4)

            OutlinedTextField(
                value = state.topics,
                onValueChange = viewModel::onTopics,
                label = { Text(stringResource(R.string.listing_topics)) },
                supportingText = { Text(stringResource(R.string.listing_topics_hint, MAX_TOPICS)) },
                isError = state.missing == NewOpportunityState.Missing.TOPICS,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth(),
            )

            Heading(R.string.where)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                LocationType.entries.forEachIndexed { index, type ->
                    SegmentedButton(
                        selected = state.locationType == type,
                        onClick = { viewModel.onLocationType(type) },
                        shape = SegmentedButtonDefaults.itemShape(index, LocationType.entries.size),
                    ) { Text(stringResource(type.label)) }
                }
            }
            if (state.locationType != LocationType.REMOTE) {
                Field(state.locationText, viewModel::onLocationText, R.string.place_hint, state.saving, singleLine = true)
            }

            Heading(R.string.when_heading)
            val needsStart = state.kind?.needsStart == true
            DateRow(
                label = stringResource(if (needsStart) R.string.starts else R.string.starts_optional),
                value = state.startDate?.let { dayText(it) + (state.startTime?.let { time -> ", " + timeText(time) }.orEmpty()) },
                onPick = { picking = Picking.START },
                onClear = { viewModel.onStartDate(null) },
            )
            if (state.startDate != null) {
                DateRow(
                    label = stringResource(R.string.ends_optional),
                    value = state.endDate?.let { dayText(it) + (state.endTime?.let { time -> ", " + timeText(time) }.orEmpty()) },
                    onPick = { picking = Picking.END },
                    onClear = { viewModel.onEndDate(null) },
                )
            }
            DateRow(
                label = stringResource(R.string.apply_by_optional),
                value = state.applyBy?.let { dayText(it) },
                onPick = { picking = Picking.APPLY_BY },
                onClear = { viewModel.onApplyBy(null) },
            )
            Text(
                stringResource(R.string.times_in_zone, state.zone.id),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().toggleable(state.isPaid, enabled = !state.saving, role = Role.Switch, onValueChange = viewModel::onPaid),
            ) {
                Text(stringResource(R.string.it_is_paid), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Switch(checked = state.isPaid, onCheckedChange = null)
            }
            if (state.isPaid) Field(state.compensation, viewModel::onCompensation, R.string.compensation_hint, state.saving, singleLine = true)
            OutlinedTextField(
                value = state.link,
                onValueChange = viewModel::onLink,
                label = { Text(stringResource(R.string.link_optional)) },
                placeholder = { Text("https://") },
                singleLine = true,
                enabled = !state.saving,
                isError = state.missing == NewOpportunityState.Missing.HTTPS,
                supportingText = { if (state.missing == NewOpportunityState.Missing.HTTPS) Text(stringResource(R.string.https_only)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Field(state.accessibilityNotes, viewModel::onAccessibility, R.string.accessibility_hint, state.saving, minLines = 2)

            state.missing?.takeIf { it != NewOpportunityState.Missing.HTTPS }?.let {
                Text(stringResource(it.hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            state.error?.let { ErrorMessage(it.reason()) }
            Text(stringResource(R.string.review_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            VyraButton(
                text = stringResource(if (viewModel.isEditing) R.string.save_listing else R.string.publish_listing),
                onClick = viewModel::save,
                enabled = state.canSave,
                loading = state.saving,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    when (picking) {
        Picking.START -> PickDate(state.startDate, viewModel.today(), onDismiss = { picking = null }) {
            viewModel.onStartDate(it)
            picking = Picking.START_TIME
        }
        Picking.START_TIME -> PickTime(R.string.start_time, state.startTime, onDismiss = { picking = null }) {
            viewModel.onStartTime(it)
            picking = null
        }
        // Most things end the day they start.
        Picking.END -> PickDate(state.endDate ?: state.startDate, viewModel.today(), onDismiss = { picking = null }) {
            viewModel.onEndDate(it)
            picking = Picking.END_TIME
        }
        Picking.END_TIME -> PickTime(R.string.end_time, state.endTime ?: state.startTime?.plusHours(1), onDismiss = { picking = null }) {
            viewModel.onEndTime(it)
            picking = null
        }
        Picking.APPLY_BY -> PickDate(state.applyBy, viewModel.today(), onDismiss = { picking = null }) {
            viewModel.onApplyBy(it)
            picking = null
        }
        null -> Unit
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.listing_discard_question)) },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.listing_discard), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.listing_keep_editing)) } },
        )
    }
}

private enum class Picking { START, START_TIME, END, END_TIME, APPLY_BY }

private val NewOpportunityState.Missing.hint
    get() = when (this) {
        NewOpportunityState.Missing.KIND -> R.string.missing_kind
        NewOpportunityState.Missing.TITLE -> R.string.missing_title
        NewOpportunityState.Missing.DESCRIPTION -> R.string.missing_description
        NewOpportunityState.Missing.PLACE -> R.string.missing_place
        NewOpportunityState.Missing.START -> R.string.missing_start
        NewOpportunityState.Missing.START_TIME -> R.string.missing_start_time
        NewOpportunityState.Missing.END_TIME -> R.string.missing_end_time
        NewOpportunityState.Missing.END_BEFORE_START -> R.string.end_before_start
        NewOpportunityState.Missing.TOPICS -> R.string.too_many_topics
        NewOpportunityState.Missing.HTTPS -> R.string.https_only
    }

@Composable
private fun Heading(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, saving: Boolean, singleLine: Boolean = false, minLines: Int = 1) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = singleLine,
        minLines = minLines,
        enabled = !saving,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DateRow(label: String, value: String?, onPick: () -> Unit, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (value != null) Text(value, color = MaterialTheme.colorScheme.secondary)
        }
        if (value != null) TextButton(onClick = onClear) { Text(stringResource(R.string.clear)) }
        OutlinedButton(onClick = onPick) { Text(stringResource(if (value == null) R.string.pick_date else R.string.change)) }
    }
}

@Composable
private fun dayText(day: LocalDate): String {
    val locale = LocalLocale.current.platformLocale
    return remember(day, locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day) }
}

@Composable
private fun timeText(time: LocalTime): String {
    val locale = LocalLocale.current.platformLocale
    return remember(time, locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(current: LocalDate?, now: Instant, onDismiss: () -> Unit, onPicked: (LocalDate) -> Unit) {
    // The picker works in UTC days; nothing in the past can be chosen.
    val today = now.atZone(ZoneOffset.UTC).toLocalDate()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
                enabled = state.selectedDateMillis != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickTime(title: Int, current: LocalTime?, onDismiss: () -> Unit, onPicked: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = current?.hour ?: 9, initialMinute = current?.minute ?: 0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPicked(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
