package com.vyra.feature.settings

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppLanguage
import com.vyra.core.data.AllowedPeople
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.InterestPicker
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow

// ---------------------------------------------------------------------------
// Privacy
// ---------------------------------------------------------------------------

private enum class AudienceQuestion(@StringRes val title: Int) {
    MENTIONS(R.string.privacy_mentions),
    TAGS(R.string.privacy_tags),
}

@Composable
fun PrivacyScreen(onBack: () -> Unit, onReviewTags: () -> Unit, viewModel: PrivacyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var goingPublic by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<AudienceQuestion?>(null) }
    val preferences = state.preferences
    SettingsPage(
        stringResource(R.string.privacy),
        onBack,
        error = state.error.takeIf { state.loaded },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        when {
            !state.loaded && state.error == null -> LoadingRow(modifier)
            !state.loaded || preferences == null ->
                ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> Column(modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.padding(16.dp)) { Intro(stringResource(R.string.privacy)) }
                SwitchRow(R.string.privacy_private, R.string.privacy_private_body, state.isPrivate == true) { on ->
                    if (on) viewModel.setPrivate(true) else goingPublic = true
                }
                GroupTitle(R.string.privacy_interactions)
                ChoiceRow(R.string.privacy_mentions, preferences.mentions) { asking = AudienceQuestion.MENTIONS }
                ChoiceRow(R.string.privacy_tags, preferences.tags) { asking = AudienceQuestion.TAGS }
                SwitchRow(R.string.privacy_review_tags, R.string.privacy_review_tags_body, preferences.reviewTags, viewModel::setReviewTags)
                // Also with the switch off: tags that were already waiting still are.
                LinkRow(R.string.privacy_tags_waiting, onClick = onReviewTags)
                GroupTitle(R.string.privacy_messages)
                SwitchRow(R.string.privacy_requests, R.string.privacy_requests_body, preferences.messageRequests, viewModel::setMessageRequests)
                SwitchRow(R.string.privacy_receipts, R.string.privacy_receipts_body, preferences.readReceipts, viewModel::setReadReceipts)
            }
        }
    }
    if (goingPublic) {
        AlertDialog(
            onDismissRequest = { goingPublic = false },
            title = { Text(stringResource(R.string.privacy_go_public_question)) },
            text = { Text(stringResource(R.string.privacy_go_public_body)) },
            confirmButton = {
                TextButton(onClick = {
                    goingPublic = false
                    viewModel.setPrivate(false)
                }) { Text(stringResource(R.string.privacy_go_public)) }
            },
            dismissButton = { TextButton(onClick = { goingPublic = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    asking?.let { question ->
        val current = if (question == AudienceQuestion.MENTIONS) preferences?.mentions else preferences?.tags
        AudienceSheet(
            question.title,
            current,
            onSelect = { if (question == AudienceQuestion.MENTIONS) viewModel.setMentions(it) else viewModel.setTags(it) },
            onDismiss = { asking = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AudienceSheet(@StringRes title: Int, selected: AllowedPeople?, onSelect: (AllowedPeople) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.selectableGroup().padding(bottom = 24.dp)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
            )
            AllowedPeople.entries.forEach { audience ->
                RadioRow(stringResource(audience.label), selected == audience) {
                    onSelect(audience)
                    onDismiss()
                }
            }
        }
    }
}

private val AllowedPeople.label
    get() = when (this) {
        AllowedPeople.EVERYONE -> R.string.audience_all
        AllowedPeople.FOLLOWING -> R.string.audience_people_you_follow
        AllowedPeople.NOBODY -> R.string.audience_no_one
    }

// ---------------------------------------------------------------------------
// Interests
// ---------------------------------------------------------------------------

@Composable
fun InterestsScreen(onBack: () -> Unit, viewModel: InterestsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) { if (state.done) onBack() }
    val loaded = state.saved != null
    SettingsPage(
        stringResource(R.string.interests),
        onBack,
        error = state.error.takeIf { loaded },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        when {
            !loaded && state.error == null -> LoadingRow(modifier)
            !loaded -> ScreenMessage(stringResource(R.string.not_loaded), state.error?.text().orEmpty(), modifier, onRetry = viewModel::load)
            else -> Column(modifier) {
                FormColumn(Modifier.weight(1f)) {
                    Intro(stringResource(R.string.interests), stringResource(R.string.interests_note))
                    InterestPicker(state.extra, state.chosen, state.personalization, viewModel::toggle, viewModel::setPersonalization)
                }
                VyraButton(
                    stringResource(R.string.save),
                    viewModel::save,
                    enabled = state.canSave || state.saving,
                    loading = state.saving,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Language
// ---------------------------------------------------------------------------

@Composable
fun LanguageScreen(onBack: () -> Unit, viewModel: LanguageViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val context = LocalContext.current
    val chosen = AppLanguage.chosen(context)
    SettingsPage(
        stringResource(R.string.app_language),
        onBack,
        error = state.error.takeIf { state.loaded },
        onErrorShown = viewModel::dismissError,
        titleInBar = false,
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.padding(16.dp)) { Intro(stringResource(R.string.app_language)) }
            GroupTitle(R.string.language_app)
            Column(Modifier.selectableGroup()) {
                (listOf(null) + AppLanguage.TAGS).forEach { tag ->
                    RadioRow(languageName(tag), chosen == tag) {
                        if (activity != null && chosen != tag) {
                            viewModel.onAppLanguage(AppLanguage.shown(context, tag))
                            AppLanguage.choose(activity, tag)
                        }
                    }
                }
            }
            GroupTitle(R.string.language_translate)
            Note(stringResource(R.string.language_translate_note), Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp))
            val error = state.error
            when {
                state.loaded -> Column(Modifier.selectableGroup()) {
                    state.languages.orEmpty().forEach { language ->
                        RadioRow(language.name, state.translateTo == language.code) { viewModel.setTranslateTo(language.code) }
                    }
                }
                error != null -> RetryRow(error, viewModel::load)
                else -> LoadingRow()
            }
        }
    }
}

/** Each language by its own name, so it can be found by someone who can't read the current one. */
@Composable
internal fun languageName(tag: String?): String = when (tag) {
    null -> stringResource(R.string.theme_system)
    "sw" -> "Kiswahili"
    else -> "English"
}

// ---------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------

@Composable
internal fun GroupTitle(@StringRes title: Int) = Text(
    stringResource(title),
    style = MaterialTheme.typography.titleSmall,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() },
)

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes body: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Note(stringResource(body))
        }
        Switch(on, onCheckedChange = null)
    }
}

/** What's chosen goes under the question, where long words have room. */
@Composable
private fun ChoiceRow(@StringRes title: Int, value: AllowedPeople, onClick: () -> Unit) = LinkRow(title, stringResource(value.label), onClick)

@Composable
internal fun LinkRow(@StringRes title: Int, value: String? = null, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            if (value != null) Note(value)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 16.dp),
    ) {
        Text(label, Modifier.weight(1f))
        RadioButton(selected, onClick = null)
    }
}
