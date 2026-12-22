package com.vyra.core.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vyra.core.common.AppError
import com.vyra.core.data.Appeal
import com.vyra.core.data.AppealStatus
import com.vyra.core.data.Decision
import com.vyra.core.data.DecisionKind
import com.vyra.core.data.ReportReason
import com.vyra.core.data.ReportTarget
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What a moderator decided and why, and how an appeal stands. The title is up to the screen. */
@Composable
fun DecisionDetails(decision: Decision, appeal: Appeal?, modifier: Modifier = Modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = modifier) {
        if (decision.kind == DecisionKind.SUSPENSION && !decision.isReversed) Text(suspendedUntil(decision.until), fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.decision_reason, stringResource(decision.reason.label)))
        if (decision.note.isNotBlank()) Quoted(R.string.decision_from_vyra, decision.note)
        if (decision.content.isNotBlank()) Quoted(R.string.decision_content, decision.content)
        if (appeal != null) {
            Quoted(R.string.appeal_yours, appeal.message)
            Text(stringResource(appeal.status.label), fontWeight = FontWeight.SemiBold)
            if (appeal.reply.isNotBlank()) Quoted(R.string.decision_from_vyra, appeal.reply)
        } else if (decision.isReversed) {
            Text(stringResource(R.string.decision_reversed), fontWeight = FontWeight.SemiBold)
        } else if (!decision.canAppeal) {
            Grey(stringResource(R.string.appeal_too_late))
        }
    }
}

/** The one appeal a decision can have. */
@Composable
fun AppealForm(message: String, onMessage: (String) -> Unit, sending: Boolean, error: AppError?, onSend: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = message,
            onValueChange = onMessage,
            label = { Text(stringResource(R.string.appeal_label)) },
            supportingText = { Text(stringResource(R.string.appeal_note)) },
            enabled = !sending,
            minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { ErrorMessage(it.text()) }
        VyraButton(
            text = stringResource(R.string.appeal_send),
            onClick = onSend,
            enabled = message.isNotBlank() || sending,
            loading = sending,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "Content removed · Post". */
@Composable
fun Decision.title(): String = listOfNotNull(
    stringResource(
        when (kind) {
            DecisionKind.CONTENT_REMOVED -> R.string.decision_removed
            DecisionKind.WARNING -> R.string.decision_warning
            DecisionKind.SUSPENSION -> R.string.decision_suspended
            DecisionKind.LIVE_ENDED -> R.string.decision_live_ended
        },
    ),
    // A live that ended was about a live.
    target?.label?.takeIf { kind != DecisionKind.LIVE_ENDED }?.let { stringResource(it) },
).joinToString(" · ")

@Composable
private fun Quoted(@StringRes label: Int, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Grey(stringResource(label))
        Text(text)
    }
}

@Composable
private fun Grey(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun suspendedUntil(until: Instant?): String {
    if (until == null) return stringResource(R.string.suspended_until_lifted)
    val locale = LocalLocale.current.platformLocale
    val date = remember(until, locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(until.atZone(ZoneId.systemDefault()))
    }
    return stringResource(if (until > Instant.now()) R.string.suspended_until else R.string.suspended_ended, date)
}

private val AppealStatus.label
    get() = when (this) {
        AppealStatus.WAITING -> R.string.appeal_waiting
        AppealStatus.UPHELD -> R.string.appeal_upheld
        AppealStatus.OVERTURNED -> R.string.appeal_overturned
    }

private val ReportTarget.label: Int?
    get() = when (this) {
        ReportTarget.POST -> R.string.about_post
        ReportTarget.COMMENT -> R.string.about_comment
        ReportTarget.STORY -> R.string.about_story
        ReportTarget.MESSAGE -> R.string.about_message
        ReportTarget.COMMUNITY -> R.string.about_community
        ReportTarget.COMMUNITY_POST -> R.string.about_community_post
        ReportTarget.COMMUNITY_COMMENT -> R.string.about_community_comment
        ReportTarget.OPPORTUNITY -> R.string.about_opportunity
        ReportTarget.LIVE -> R.string.about_live
        ReportTarget.LIVE_COMMENT -> R.string.about_live_comment
        ReportTarget.USER -> null
    }

@get:StringRes
val ReportReason.label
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
