package com.vyra.feature.safety

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text

/**
 * Reporting as on Instagram, in steps: the reason from a list, then anything to add, then thanks, with blocking
 * offered once the report is in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(onBack: () -> Unit, viewModel: ReportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details = state.reason != null && !state.sent
    // Back from the details goes to the reasons first, not out of the report.
    BackHandler(enabled = details) { viewModel.changeReason() }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.report), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (details) {
                        IconButton(onClick = viewModel::changeReason, enabled = !state.working) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    if (!state.sent) {
                        IconButton(onClick = onBack) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when {
                state.sent -> Thanks(state, viewModel, onBack)
                state.reason != null -> Details(state.reason!!, state, viewModel)
                else -> Reasons(viewModel)
            }
        }
    }
}

@Composable
private fun Reasons(viewModel: ReportViewModel) {
    val route = viewModel.route
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Intro(
            when (route.target) {
                ReportTarget.POST, ReportTarget.COMMUNITY_POST -> stringResource(R.string.report_post)
                ReportTarget.COMMENT, ReportTarget.COMMUNITY_COMMENT, ReportTarget.LIVE_COMMENT -> stringResource(R.string.report_comment)
                ReportTarget.STORY -> stringResource(R.string.report_story)
                ReportTarget.MESSAGE -> stringResource(R.string.report_message)
                ReportTarget.USER -> stringResource(R.string.report_user, route.username)
                ReportTarget.COMMUNITY -> stringResource(R.string.report_community)
                ReportTarget.OPPORTUNITY -> stringResource(R.string.report_opportunity)
                ReportTarget.LIVE -> stringResource(R.string.report_live_why)
            },
            stringResource(R.string.report_privacy),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        ReportReason.entries.forEach { reason ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button) { viewModel.onReason(reason) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(stringResource(reason.label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Details(reason: ReportReason, state: ReportState, viewModel: ReportViewModel) {
    Column(Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            Intro(stringResource(reason.label), stringResource(R.string.details_note))
            OutlinedTextField(
                value = state.details,
                onValueChange = viewModel::onDetails,
                placeholder = { Text(stringResource(R.string.details)) },
                enabled = !state.working,
                minLines = 4,
                maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            state.error?.let { ErrorMessage(it.text(), Modifier.padding(horizontal = 16.dp)) }
        }
        VyraButton(
            text = stringResource(R.string.send_report),
            onClick = viewModel::send,
            loading = state.working,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        )
    }
}

@Composable
private fun Thanks(state: ReportState, viewModel: ReportViewModel, onDone: () -> Unit) {
    val username = viewModel.route.username
    Column(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 32.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(72.dp).background(VyraColors.Action, CircleShape),
            ) { Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
            Text(
                stringResource(R.string.sent_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
            )
            Text(
                stringResource(R.string.sent_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.size(12.dp))
            // A community has nobody to block.
            if (username.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (state.blocked) {
                    Text(
                        stringResource(R.string.blocked, username),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !state.working, role = Role.Button, onClick = viewModel::block)
                            .padding(16.dp),
                    ) {
                        Icon(Icons.Outlined.Block, null, tint = MaterialTheme.colorScheme.error)
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.block_user, username),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                stringResource(R.string.block_body),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            state.error?.let { ErrorMessage(it.text(), Modifier.padding(horizontal = 16.dp)) }
        }
        VyraButton(
            stringResource(R.string.report_done),
            onDone,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
        )
    }
}

@Composable
private fun Intro(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(16.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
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
