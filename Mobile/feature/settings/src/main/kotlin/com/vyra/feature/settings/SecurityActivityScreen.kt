package com.vyra.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.SecurityEvent
import com.vyra.core.data.SecurityEventKind
import com.vyra.core.ui.dayText
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeText
import java.time.ZoneId

/** What happened to the account's security, so someone can spot what wasn't them. */
@Composable
fun SecurityActivityScreen(
    onBack: () -> Unit,
    onPassword: () -> Unit,
    onDevices: () -> Unit,
    viewModel: SecurityActivityViewModel = hiltViewModel(),
) {
    val events = viewModel.events.collectAsLazyPagingItems()
    // Back from changing the password, that's on the list too.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) events.refresh()
        shown = true
        onPauseOrDispose { }
    }
    SettingsPage(stringResource(R.string.security_activity), onBack, titleInBar = false) { modifier ->
        LazyColumn(modifier) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Intro(stringResource(R.string.security_activity), stringResource(R.string.security_activity_note))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(stringResource(R.string.password_entry), onPassword)
                        SmallButton(stringResource(R.string.devices), onDevices)
                    }
                }
            }
            pagingStatus(events) { Note(stringResource(R.string.security_nothing), Modifier.padding(16.dp)) }
            items(events.itemCount, key = events.itemKey { it.id }) { index -> events[index]?.let { EventRow(it) } }
            pagingFooter(events)
        }
    }
}

@Composable
private fun EventRow(event: SecurityEvent) {
    // Someone got in the way of these: worth a second look.
    val failed = event.kind == SecurityEventKind.LOGIN_FAILED || event.kind == SecurityEventKind.TWO_FACTOR_FAILED
    IconRow(
        icon = if (failed) Icons.Outlined.WarningAmber else Icons.Outlined.Info,
        title = stringResource(event.kind.label()),
        subtitle = {
            val from = listOfNotNull(event.deviceName.ifBlank { null }, event.ipAddress).joinToString(" · ")
            if (from.isNotEmpty()) {
                Text(from, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            // The exact time, to compare with what the person was doing then.
            val at = event.at.atZone(ZoneId.systemDefault())
            Text(
                dayText(at.toLocalDate()) + ", " + timeText(at.toLocalTime()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        },
    )
}

private fun SecurityEventKind?.label(): Int = when (this) {
    SecurityEventKind.REGISTER -> R.string.security_event_register
    SecurityEventKind.LOGIN -> R.string.security_event_login
    SecurityEventKind.LOGIN_FAILED -> R.string.security_event_login_failed
    SecurityEventKind.LOGOUT -> R.string.security_event_logout
    SecurityEventKind.LOGOUT_ALL -> R.string.security_event_logout_all
    SecurityEventKind.PASSWORD_CHANGED -> R.string.security_event_password_changed
    SecurityEventKind.PASSWORD_RESET_REQUESTED -> R.string.security_event_password_reset_requested
    SecurityEventKind.PASSWORD_RESET -> R.string.security_event_password_reset
    SecurityEventKind.PRIVACY_CHANGED -> R.string.security_event_privacy_changed
    SecurityEventKind.DATA_EXPORT_REQUESTED -> R.string.security_event_data_export_requested
    SecurityEventKind.SESSION_REVOKED -> R.string.security_event_session_revoked
    SecurityEventKind.EMAIL_VERIFIED -> R.string.security_event_email_verified
    SecurityEventKind.EMAIL_CHANGE_REQUESTED -> R.string.security_event_email_change_requested
    SecurityEventKind.EMAIL_CHANGED -> R.string.security_event_email_changed
    SecurityEventKind.TWO_FACTOR_ENABLED -> R.string.security_event_two_factor_enabled
    SecurityEventKind.TWO_FACTOR_DISABLED -> R.string.security_event_two_factor_disabled
    SecurityEventKind.TWO_FACTOR_FAILED -> R.string.security_event_two_factor_failed
    SecurityEventKind.TWO_FACTOR_RECOVERY_USED -> R.string.security_event_two_factor_recovery_used
    SecurityEventKind.SOCIAL_LINKED -> R.string.security_event_social_linked
    SecurityEventKind.SOCIAL_UNLINKED -> R.string.security_event_social_unlinked
    null -> R.string.security_event_other
}
