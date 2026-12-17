package com.vyra.feature.auth

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppError
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraLogo
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import com.vyra.core.designsystem.R as DesignR

/** The brand screen is dark in both themes, so its colours are fixed. */
@Composable
internal fun WelcomeScreen(
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onNext: (NextStep) -> Unit,
    viewModel: WelcomeViewModel = hiltViewModel(),
    google: GoogleSignIn,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.next) {
        state.next?.let {
            viewModel.onNavigated()
            onNext(it)
        }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        modifier = Modifier
            .fillMaxSize()
            .background(VyraColors.Night)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        VyraLogo(width = 140.dp)
        Text(
            stringResource(DesignR.string.app_brand),
            color = Color.White,
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Black,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.tagline),
            color = Color(0xFFD5D6F0),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.padding(top = 32.dp))
        val width = Modifier.widthIn(max = 420.dp).fillMaxWidth()
        VyraButton(
            text = stringResource(R.string.create_account),
            onClick = {
                viewModel.onCreateAccount()
                onCreateAccount()
            },
            enabled = !state.loading,
            modifier = width,
        )
        if (state.showGoogle && activity != null) {
            BrandOutlinedButton(
                text = stringResource(if (state.loading) DesignR.string.loading else R.string.continue_google),
                enabled = !state.loading,
                onClick = {
                    viewModel.onGoogleStarted()
                    scope.launch { viewModel.onGoogleResult(google.request(activity)) }
                },
                modifier = width,
                icon = { Image(painterResource(R.drawable.ic_google), contentDescription = null) },
            )
        }
        BrandOutlinedButton(stringResource(R.string.sign_in), !state.loading, onSignIn, width)
        val error = if (state.googleFailed) stringResource(R.string.google_failed) else state.error?.text()
        if (error != null) {
            Text(error, color = Color(0xFFFF8A9B), textAlign = TextAlign.Center, modifier = width)
        }
    }
}

@Composable
private fun BrandOutlinedButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    icon: (@Composable () -> Unit)? = null,
) {
    OutlinedButton(onClick, enabled = enabled, shape = CircleShape, modifier = modifier.heightIn(min = 52.dp)) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(12.dp))
        }
        Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * A form for people who aren't signed in: a bold title, what it's for, the fields, and [footer] kept at the bottom,
 * as on Instagram's sign-in screens. With [logo] the title is centred under the VYRA logo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormScreen(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    logo: Boolean = false,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val autofill = LocalAutofillManager.current
    // Leaving unfinished: without this, password managers offer to save what was typed.
    val leave = {
        autofill?.cancel()
        onBack()
    }
    BackHandler(onBack = leave)
    Scaffold(topBar = { TopAppBar(title = {}, navigationIcon = { BackButton(leave) }) }) { padding ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = if (logo) Alignment.CenterHorizontally else Alignment.Start,
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                ) {
                    if (logo) VyraLogo(width = 88.dp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = if (logo) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = if (logo) TextAlign.Center else TextAlign.Start,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    // The fields stay full width even under a centred title.
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth(), content = content)
                }
            }
            if (footer != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.widthIn(max = 468.dp).fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
                    content = footer,
                )
            }
        }
    }
}

/** Instagram's outlined "Create new account" at the bottom of signing in. */
@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(text, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
}

private fun emailKeyboard(action: ImeAction) = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Email,
    imeAction = action,
)

@Composable
internal fun SignInScreen(
    onBack: () -> Unit,
    onForgotPassword: () -> Unit,
    onCreateAccount: () -> Unit,
    onNext: (NextStep) -> Unit,
    viewModel: SignInViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.next) {
        state.next?.let {
            viewModel.onNavigated()
            onNext(it)
        }
    }
    FormScreen(
        stringResource(R.string.welcome_back),
        onBack,
        logo = true,
        footer = { SecondaryButton(stringResource(R.string.create_new_account), onCreateAccount) },
    ) {
        VyraTextField(
            value = state.login,
            onValueChange = viewModel::onLogin,
            label = stringResource(R.string.login_label),
            autofill = ContentType.Username + ContentType.EmailAddress,
            keyboardOptions = emailKeyboard(ImeAction.Next),
        )
        VyraTextField(
            value = state.password,
            onValueChange = viewModel::onPassword,
            label = stringResource(R.string.password_label),
            password = true,
            autofill = ContentType.Password,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
        )
        state.error?.let { ErrorMessage(it.text()) }
        VyraButton(
            text = stringResource(R.string.sign_in),
            onClick = viewModel::submit,
            enabled = state.canSubmit || state.loading,
            loading = state.loading,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = onForgotPassword, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.forgot_password), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun TwoFactorScreen(onBack: () -> Unit, viewModel: TwoFactorViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (!viewModel.hasChallenge) onBack() }
    FormScreen(stringResource(R.string.two_factor_title), onBack, subtitle = stringResource(R.string.two_factor_body)) {
        VyraTextField(
            value = state.code,
            onValueChange = viewModel::onCode,
            label = stringResource(R.string.code_label),
            // Recovery codes contain letters, so this isn't a number keyboard.
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
        )
        state.error?.let { ErrorMessage(it.text()) }
        VyraButton(
            text = stringResource(R.string.verify),
            onClick = viewModel::submit,
            enabled = state.canSubmit || state.loading,
            loading = state.loading,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SignUpScreen(onBack: () -> Unit, onSignIn: () -> Unit, viewModel: SignUpViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val errors = state.fieldErrors
    val googleEmail = state.googleEmail
    FormScreen(
        stringResource(if (googleEmail != null) R.string.finish_sign_up else R.string.join_vyra),
        onBack,
        subtitle = if (googleEmail != null) stringResource(R.string.signing_up_as, googleEmail) else stringResource(R.string.sign_up_body),
        // Someone finishing a Google sign-up already has a way in.
        footer = if (googleEmail != null) null else {
            {
                TextButton(onClick = onSignIn) {
                    Text(stringResource(R.string.have_account), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.sign_in), fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) {
        VyraTextField(
            value = state.name,
            onValueChange = viewModel::onName,
            label = stringResource(R.string.name_label),
            error = errors["display_name"],
            autofill = ContentType.PersonFullName,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
        )
        val usernameHint = stringResource(R.string.username_hint)
        VyraTextField(
            value = state.username,
            onValueChange = viewModel::onUsername,
            label = stringResource(R.string.username_label),
            hint = usernameHint,
            error = errors["username"] ?: usernameHint.takeIf { state.usernameInvalid },
            autofill = ContentType.NewUsername,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Next,
            ),
        )
        if (googleEmail == null) {
            var leftEmail by rememberSaveable { mutableStateOf(false) }
            VyraTextField(
                value = state.email,
                onValueChange = viewModel::onEmail,
                label = stringResource(R.string.email_label),
                error = errors["email"]
                    ?: stringResource(R.string.email_invalid).takeIf { leftEmail && state.emailInvalid },
                autofill = ContentType.EmailAddress,
                keyboardOptions = emailKeyboard(ImeAction.Next),
            )
            VyraTextField(
                value = state.password,
                onValueChange = {
                    leftEmail = true
                    viewModel.onPassword(it)
                },
                label = stringResource(R.string.password_label),
                hint = stringResource(R.string.password_hint),
                // Checks that compare fields, such as "too similar to the username", arrive without a field.
                error = errors["password"],
                password = true,
                autofill = ContentType.NewPassword,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
        }
        BirthDateField(state.birthDate, errors["birth_date"], viewModel::onBirthDate)
        TermsRow(state, viewModel::onAcceptTerms)
        state.error?.let { if (errors.isEmpty()) ErrorMessage(it.text()) }
        VyraButton(
            text = stringResource(R.string.create_account),
            onClick = viewModel::submit,
            enabled = state.canSubmit || state.loading,
            loading = state.loading,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TermsRow(state: SignUpState, onChange: (Boolean) -> Unit) {
    val uris = LocalUriHandler.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(state.acceptTerms, role = Role.Checkbox, onValueChange = onChange),
    ) {
        Checkbox(checked = state.acceptTerms, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
        Text(stringResource(R.string.accept_terms), style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        state.documents.forEach { document ->
            TextButton(onClick = { runCatching { uris.openUri(document.url) } }) {
                Text(document.title, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDateField(date: LocalDate?, error: String?, onDate: (LocalDate) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        Text(stringResource(R.string.birth_date_label), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = { open = true },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 4.dp),
        ) {
            Text(
                date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
                    ?: stringResource(R.string.choose_date),
            )
        }
        Text(
            error ?: stringResource(R.string.birth_date_hint),
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
        )
    }
    if (open) {
        val today = LocalDate.now()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            yearRange = (today.year - 120)..today.year,
            // Typing a birth date is much quicker than scrolling back through the years.
            initialDisplayMode = DisplayMode.Input,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toDate() <= today
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    enabled = picker.selectedDateMillis != null,
                    onClick = {
                        picker.selectedDateMillis?.let { onDate(it.toDate()) }
                        open = false
                    },
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(picker) }
    }
}

/** The date picker works in UTC. */
private fun Long.toDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@Composable
internal fun ResetScreen(onBack: () -> Unit, viewModel: ResetViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FormScreen(stringResource(R.string.reset_title), onBack, subtitle = stringResource(R.string.reset_body)) {
        VyraTextField(
            value = state.email,
            onValueChange = viewModel::onEmail,
            label = stringResource(R.string.email_label),
            error = (state.error as? AppError.Api)?.fields?.get("email"),
            autofill = ContentType.EmailAddress,
            keyboardOptions = emailKeyboard(ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { viewModel.submit() }),
        )
        state.error?.let { if ((it as? AppError.Api)?.fields.isNullOrEmpty()) ErrorMessage(it.text()) }
        state.sentTo?.let { email ->
            // Plainly done, as Instagram shows a sent link, rather than one more line under the field.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
                    .padding(16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Icon(Icons.Outlined.MarkEmailRead, null, tint = VyraColors.Success)
                Text(stringResource(R.string.reset_sent, email))
            }
        }
        VyraButton(
            text = stringResource(R.string.send_link),
            onClick = viewModel::submit,
            enabled = state.canSubmit || state.loading,
            loading = state.loading,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
