package com.vyra.feature.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow

/** The account's address: whether it's confirmed, and moving to another one. */
@Composable
fun EmailScreen(onBack: () -> Unit, onSetPassword: () -> Unit, viewModel: EmailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose {}
    }
    val sent = state.sentTo?.let { stringResource(R.string.email_sent_to, it) }
    LaunchedEffect(sent) {
        if (sent != null) {
            Toast.makeText(context, sent, Toast.LENGTH_LONG).show()
            viewModel.onSentShown()
        }
    }
    val current = state.current
    SettingsPage(
        stringResource(R.string.email),
        onBack,
        error = state.error.general("email", "password").takeIf { state.loaded },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        when {
            !state.loaded && state.error == null -> LoadingRow(modifier)
            !state.loaded || current == null ->
                ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> FormColumn(modifier) {
                Intro(stringResource(R.string.email), stringResource(R.string.email_body))
                Panel {
                    if (current.isConfirmed) {
                        StatusTitle(Icons.Outlined.CheckCircle, current.email, VyraColors.Success)
                        Note(stringResource(R.string.email_confirmed))
                    } else {
                        StatusTitle(Icons.Outlined.MailOutline, current.email)
                        Note(stringResource(R.string.email_not_confirmed))
                        SmallButton(stringResource(R.string.email_send_link), viewModel::sendConfirmation, enabled = !state.working)
                    }
                }
                val pending = current.pending
                when {
                    pending != null -> Panel {
                        StatusTitle(Icons.Outlined.HourglassTop, pending)
                        Note(stringResource(R.string.email_waiting))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton(stringResource(R.string.email_send_again), viewModel::resend, enabled = !state.working)
                            SmallButton(stringResource(R.string.email_cancel_change), viewModel::cancelChange, enabled = !state.working)
                        }
                    }
                    state.hasPassword == false -> {
                        Note(stringResource(R.string.email_needs_password))
                        VyraButton(stringResource(R.string.set_password), onSetPassword, modifier = Modifier.fillMaxWidth())
                    }
                    else -> ChangeForm(state, viewModel)
                }
            }
        }
    }
}

@Composable
private fun ChangeForm(state: EmailPageState, viewModel: EmailViewModel) {
    Text(stringResource(R.string.email_change), fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    VyraTextField(
        state.email,
        viewModel::onEmail,
        stringResource(R.string.email_new),
        error = state.error.field("email"),
        hint = stringResource(R.string.email_new_hint),
        autofill = ContentType.EmailAddress,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
    )
    VyraTextField(
        state.password,
        viewModel::onPassword,
        stringResource(R.string.password),
        error = state.error.field("password"),
        hint = stringResource(R.string.delete_password_hint),
        autofill = ContentType.Password,
        password = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.change() }),
    )
    VyraButton(
        stringResource(R.string.email_send_link),
        viewModel::change,
        enabled = state.canChange || state.working,
        loading = state.working,
        modifier = Modifier.fillMaxWidth(),
    )
}
