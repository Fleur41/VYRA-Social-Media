package com.vyra.feature.safety

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(onBack: () -> Unit, viewModel: ReportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.report)) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (state.sent) Sent(state, viewModel, onBack) else Form(state, viewModel)
        }
    }
}

@Composable
private fun Form(state: ReportState, viewModel: ReportViewModel) {
    val route = viewModel.route
    Text(
        when (route.target) {
            ReportTarget.POST -> stringResource(R.string.report_post)
            ReportTarget.COMMENT -> stringResource(R.string.report_comment)
            ReportTarget.STORY -> stringResource(R.string.report_story)
            ReportTarget.MESSAGE -> stringResource(R.string.report_message)
            ReportTarget.USER -> stringResource(R.string.report_user, route.username)
            ReportTarget.COMMUNITY -> stringResource(R.string.report_community)
            ReportTarget.COMMUNITY_POST -> stringResource(R.string.report_post)
            ReportTarget.COMMUNITY_COMMENT -> stringResource(R.string.report_comment)
            ReportTarget.OPPORTUNITY -> stringResource(R.string.report_opportunity)
            ReportTarget.LIVE -> stringResource(R.string.report_live_why)
            ReportTarget.LIVE_COMMENT -> stringResource(R.string.report_comment)
        },
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    Text(stringResource(R.string.report_privacy), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.selectableGroup()) {
        ReportReason.entries.forEach { reason ->
            val selected = state.reason == reason
            ListItem(
                headlineContent = { Text(stringResource(reason.label)) },
                leadingContent = { RadioButton(selected, onClick = null) },
                modifier = Modifier.selectable(selected, role = Role.RadioButton) { viewModel.onReason(reason) },
            )
        }
    }
    OutlinedTextField(
        value = state.details,
        onValueChange = viewModel::onDetails,
        label = { Text(stringResource(R.string.details)) },
        enabled = !state.working,
        maxLines = 5,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    state.error?.let { ErrorMessage(it.text()) }
    VyraButton(
        text = stringResource(R.string.send_report),
        onClick = viewModel::send,
        enabled = state.reason != null,
        loading = state.working,
    )
}

@Composable
private fun Sent(state: ReportState, viewModel: ReportViewModel, onDone: () -> Unit) {
    val username = viewModel.route.username
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(stringResource(R.string.sent_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.sent_body))
        if (state.blocked) Text(stringResource(R.string.blocked, username))
    }
    // A community has nobody to block.
    if (!state.blocked && username.isNotEmpty()) {
        Text(stringResource(R.string.block_body), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = viewModel::block, enabled = !state.working, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.block_user, username))
        }
    }
    state.error?.let { ErrorMessage(it.text()) }
    VyraButton(stringResource(R.string.report_done), onDone)
}

private val ReportReason.label
    get() = when (this) {
        ReportReason.SPAM -> R.string.reason_spam
        ReportReason.HARASSMENT -> R.string.reason_harassment
        ReportReason.HATE -> R.string.reason_hate
        ReportReason.VIOLENCE -> R.string.reason_violence
        ReportReason.NUDITY -> R.string.reason_nudity
        ReportReason.SCAM -> R.string.reason_scam
        ReportReason.IMPERSONATION -> R.string.reason_impersonation
        ReportReason.INTELLECTUAL_PROPERTY -> R.string.reason_ip
        ReportReason.SELF_HARM -> R.string.reason_self_harm
        ReportReason.OTHER -> R.string.reason_other
    }
