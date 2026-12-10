package com.vyra.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.User
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.PersonRow
import com.vyra.core.designsystem.R as DesignR

/** Shows onboarding to an account that hasn't done it yet, and [content] otherwise. */
@Composable
fun OnboardingGate(content: @Composable () -> Unit) {
    val viewModel: OnboardingViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (state.phase) {
        OnboardingPhase.CHECKING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        OnboardingPhase.DONE -> content()
        OnboardingPhase.INTERESTS -> InterestsStep(state, viewModel)
        OnboardingPhase.PEOPLE -> PeopleStep(state, viewModel)
    }
}

/** Hashtags people often follow, each saved in English and shown in the app's language. */
private enum class Interest(val tag: String, @StringRes val label: Int) {
    MUSIC("music", R.string.interest_music),
    FOOTBALL("football", R.string.interest_football),
    ART("art", R.string.interest_art),
    FASHION("fashion", R.string.interest_fashion),
    FOOD("food", R.string.interest_food),
    TRAVEL("travel", R.string.interest_travel),
    PHOTOGRAPHY("photography", R.string.interest_photography),
    TECH("tech", R.string.interest_tech),
    GAMING("gaming", R.string.interest_gaming),
    DANCE("dance", R.string.interest_dance),
    FITNESS("fitness", R.string.interest_fitness),
    COMEDY("comedy", R.string.interest_comedy),
    BOOKS("books", R.string.interest_books),
    FILM("film", R.string.interest_film),
    NATURE("nature", R.string.interest_nature),
    BUSINESS("business", R.string.interest_business),
    EDUCATION("education", R.string.interest_education),
    BEAUTY("beauty", R.string.interest_beauty),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestsStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    val builtIn = Interest.entries.map { it.tag }.toSet()
    val picked = state.chosen.isNotEmpty() || state.personalization
    Step(
        title = stringResource(R.string.interests_title),
        body = stringResource(R.string.interests_body),
        onBack = null,
        bottom = {
            if (state.personalization && state.chosen.isEmpty()) {
                Text(stringResource(R.string.interests_activity_only), style = MaterialTheme.typography.bodySmall)
            }
            VyraButton(
                stringResource(if (picked) R.string.next else R.string.skip),
                onClick = viewModel::next,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.trending.filter { it !in builtIn }.forEach { tag -> InterestChip("#$tag", tag in state.chosen) { viewModel.toggle(tag) } }
            Interest.entries.forEach { interest ->
                InterestChip(stringResource(interest.label), interest.tag in state.chosen) { viewModel.toggle(interest.tag) }
            }
        }
        // Off unless the person turns it on: interests only count with it.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(state.personalization, role = Role.Switch, onValueChange = viewModel::setPersonalization),
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.personalization))
                Text(
                    stringResource(R.string.personalization_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(state.personalization, onCheckedChange = null)
        }
        if (state.chosen.isNotEmpty() && !state.personalization) {
            Text(
                stringResource(R.string.interests_need_personalization),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun InterestChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null) }) else null,
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun PeopleStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    BackHandler(onBack = viewModel::back)
    Step(
        title = stringResource(R.string.people_title),
        body = stringResource(R.string.people_body),
        onBack = viewModel::back,
        scrolls = false,
        bottom = {
            state.error?.let { ErrorMessage(it.text()) }
            VyraButton(stringResource(R.string.done), onClick = viewModel::finish, loading = state.saving, modifier = Modifier.fillMaxWidth())
            if (state.error != null && !state.saving) {
                TextButton(onClick = viewModel::later, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.not_now)) }
            }
        },
    ) {
        val people = state.people
        when {
            people == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            people.isEmpty() -> Text(stringResource(R.string.people_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(Modifier.fillMaxWidth()) {
                items(people, key = { it.id }) { user ->
                    PersonRow(user, onClick = null) {
                        FollowButton(state.follows[user.username] ?: FollowStatus.NONE, user.username in state.busy) {
                            viewModel.toggleFollow(user)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowButton(status: FollowStatus, busy: Boolean, onClick: () -> Unit) {
    when (status) {
        FollowStatus.NONE -> Button(onClick = onClick, enabled = !busy) { Text(stringResource(R.string.follow)) }
        FollowStatus.FOLLOWING -> OutlinedButton(onClick = onClick, enabled = !busy) { Text(stringResource(R.string.onboarding_following)) }
        FollowStatus.PENDING -> OutlinedButton(onClick = onClick, enabled = !busy) { Text(stringResource(R.string.requested)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Step(
    title: String,
    body: String,
    onBack: (() -> Unit)?,
    bottom: @Composable () -> Unit,
    scrolls: Boolean = true,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(DesignR.string.back)) }
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { bottom() }
        },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}
