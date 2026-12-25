package com.vyra.feature.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Turning two-factor authentication on and off, one step at a time on the same page. */
@Composable
fun TwoFactorSettingsScreen(
    onBack: () -> Unit,
    onSetPassword: () -> Unit,
    viewModel: TwoFactorSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val inSteps = state.step != TwoFactorStep.STATUS
    BackHandler(enabled = inSteps) { viewModel.close() }
    SettingsPage(
        stringResource(R.string.tfa_title),
        onBack = if (inSteps) viewModel::close else onBack,
        error = state.pageError.takeIf { state.loaded },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        when {
            !state.loaded && state.error == null -> LoadingRow(modifier)
            !state.loaded -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> FormColumn(modifier) {
                when (state.step) {
                    TwoFactorStep.STATUS -> StatusStep(state, viewModel::open, onSetPassword)
                    TwoFactorStep.PASSWORD -> {
                        Intro(stringResource(R.string.tfa_password_title), stringResource(R.string.tfa_password_body))
                        PasswordField(state, viewModel)
                        ContinueButton(R.string.tfa_continue, state, viewModel)
                    }
                    TwoFactorStep.KEY -> KeyStep(state, viewModel)
                    TwoFactorStep.CODES -> CodesStep(state.recoveryCodes, onDone = viewModel::close)
                    TwoFactorStep.NEW_CODES -> {
                        Intro(stringResource(R.string.tfa_new_codes), stringResource(R.string.tfa_new_codes_body))
                        CodeField(state, viewModel, R.string.tfa_code)
                        ContinueButton(R.string.tfa_new_codes, state, viewModel)
                    }
                    TwoFactorStep.TURN_OFF -> {
                        Intro(stringResource(R.string.tfa_turn_off_title), stringResource(R.string.tfa_turn_off_body))
                        PasswordField(state, viewModel)
                        CodeField(state, viewModel, R.string.tfa_code_or_recovery, recoveryAllowed = true)
                        Button(
                            onClick = viewModel::submit,
                            enabled = state.canContinue,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text(stringResource(if (state.working) R.string.tfa_turning_off else R.string.tfa_turn_off), fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusStep(state: TwoFactorSettingsState, onOpen: (TwoFactorStep) -> Unit, onSetPassword: () -> Unit) {
    val status = state.status ?: return
    Intro(stringResource(R.string.tfa_title), stringResource(R.string.tfa_body))
    if (!status.enabled) {
        if (status.required) Note(stringResource(R.string.tfa_required))
        if (state.hasPassword == true) {
            VyraButton(stringResource(R.string.tfa_turn_on), { onOpen(TwoFactorStep.PASSWORD) }, modifier = Modifier.fillMaxWidth())
        } else {
            Note(stringResource(R.string.tfa_needs_password))
            VyraButton(stringResource(R.string.set_password), onSetPassword, modifier = Modifier.fillMaxWidth())
        }
        return
    }
    Panel {
        StatusTitle(Icons.Outlined.CheckCircle, stringResource(R.string.tfa_on), VyraColors.Success)
        Note(stringResource(R.string.tfa_on_body))
    }
    Panel {
        StatusTitle(Icons.Outlined.Lock, stringResource(R.string.tfa_recovery_codes))
        Note(
            if (status.recoveryCodesLeft == 0) {
                stringResource(R.string.tfa_no_codes_left)
            } else {
                pluralStringResource(R.plurals.tfa_codes_left, status.recoveryCodesLeft, status.recoveryCodesLeft)
            },
        )
        SmallButton(stringResource(R.string.tfa_new_codes), { onOpen(TwoFactorStep.NEW_CODES) })
    }
    if (status.required) {
        Note(stringResource(R.string.tfa_required))
    } else if (state.hasPassword == true) {
        SmallButton(stringResource(R.string.tfa_turn_off), { onOpen(TwoFactorStep.TURN_OFF) })
    } else {
        Note(stringResource(R.string.tfa_needs_password))
        SmallButton(stringResource(R.string.set_password), onSetPassword)
    }
}

@Composable
private fun KeyStep(state: TwoFactorSettingsState, viewModel: TwoFactorSettingsViewModel) {
    val setup = state.setup ?: return
    val context = LocalContext.current
    Intro(stringResource(R.string.tfa_key_title), stringResource(R.string.tfa_key_body))
    Panel {
        VyraButton(
            stringResource(R.string.tfa_open_app),
            { if (!context.openAuthenticator(setup.uri)) context.toast(R.string.tfa_no_app) },
            modifier = Modifier.fillMaxWidth(),
        )
        Note(stringResource(R.string.tfa_scan))
        QrCode(setup.uri, stringResource(R.string.tfa_qr), 220.dp, Modifier.align(Alignment.CenterHorizontally))
        Note(stringResource(R.string.tfa_type_key))
        // In fours, which are easier to copy by eye. Authenticator apps ignore the spaces.
        SelectionContainer {
            Text(setup.key.chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
        }
        SmallButton(stringResource(R.string.tfa_copy_key), { context.copySecret(setup.key) })
    }
    CodeField(state, viewModel, R.string.tfa_code)
    ContinueButton(R.string.tfa_turn_on, state, viewModel)
}

@Composable
private fun CodesStep(codes: List<String>, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val text = stringResource(R.string.tfa_file_heading) + "\n\n" + codes.joinToString("\n") + "\n"
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch { context.toast(if (context.write(uri, text)) R.string.tfa_saved else R.string.tfa_not_saved) }
    }
    Intro(stringResource(R.string.tfa_codes_title), stringResource(R.string.tfa_codes_body))
    Panel {
        SelectionContainer {
            Text(codes.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(stringResource(R.string.tfa_copy_codes), { context.copySecret(codes.joinToString("\n")) })
            SmallButton(stringResource(R.string.tfa_save_file), {
                try {
                    save.launch("vyra-recovery-codes.txt")
                } catch (_: ActivityNotFoundException) {
                    context.toast(R.string.tfa_not_saved)
                }
            })
        }
    }
    VyraButton(stringResource(R.string.tfa_codes_done), onDone, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PasswordField(state: TwoFactorSettingsState, viewModel: TwoFactorSettingsViewModel) = VyraTextField(
    state.password,
    viewModel::onPassword,
    stringResource(R.string.password),
    error = state.error.field("password"),
    hint = stringResource(R.string.delete_password_hint),
    autofill = ContentType.Password,
    password = true,
    keyboardOptions = KeyboardOptions(
        keyboardType = KeyboardType.Password,
        imeAction = if (state.step == TwoFactorStep.PASSWORD) ImeAction.Done else ImeAction.Next,
    ),
    keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
)

@Composable
private fun CodeField(
    state: TwoFactorSettingsState,
    viewModel: TwoFactorSettingsViewModel,
    label: Int,
    /** Recovery codes have letters, so they need the full keyboard. */
    recoveryAllowed: Boolean = false,
) = VyraTextField(
    state.code,
    viewModel::onCode,
    stringResource(label),
    error = state.codeError,
    keyboardOptions = KeyboardOptions(
        autoCorrectEnabled = false,
        keyboardType = if (recoveryAllowed) KeyboardType.Ascii else KeyboardType.Number,
        imeAction = ImeAction.Done,
    ),
    keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
)

@Composable
private fun ContinueButton(label: Int, state: TwoFactorSettingsState, viewModel: TwoFactorSettingsViewModel) = VyraButton(
    stringResource(label),
    viewModel::submit,
    enabled = state.canContinue || state.working,
    loading = state.working,
    modifier = Modifier.fillMaxWidth(),
)

/** `false` when no app on the phone takes authenticator keys. */
private fun Context.openAuthenticator(uri: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Marked sensitive, so Android 13 and later don't show it in the copy preview. */
private fun Context.copySecret(text: String) {
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(getString(R.string.tfa_title), text)
    // The key behind ClipDescription.EXTRA_IS_SENSITIVE, which older versions ignore.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    clipboard.setPrimaryClip(clip)
    // Newer versions say so themselves.
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) toast(R.string.tfa_copied)
}

private suspend fun Context.write(uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
    runCatching { checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(text.toByteArray()) } }.isSuccess
}

private fun Context.toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
