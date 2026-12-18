package com.vyra.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.User
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.InterestPicker
import com.vyra.core.ui.PersonRow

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

@Composable
private fun InterestsStep(state: OnboardingState, viewModel: OnboardingViewModel) {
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
        InterestPicker(
            extra = state.trending,
            chosen = state.chosen,
            personalization = state.personalization,
            onToggle = viewModel::toggle,
            onPersonalization = viewModel::setPersonalization,
        )
    }
}

@Composable
private fun PeopleStep(state: OnboardingState, viewModel: OnboardingViewModel) {
    BackHandler(onBack = viewModel::back)
    Step(
        title = stringResource(R.string.people_title),
        body = stringResource(R.string.people_body),
        onBack = viewModel::back,
        scrolls = false,
        inset = false,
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
            people.isEmpty() -> Text(
                stringResource(R.string.people_none),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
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

/** Instagram's small buttons: Follow in the brand colour, Following and Requested in grey. */
@Composable
private fun FollowButton(status: FollowStatus, busy: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val padding = PaddingValues(horizontal = 16.dp)
    val modifier = Modifier.height(32.dp)
    val label: @Composable (Int) -> Unit = { text ->
        Text(stringResource(text), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    if (status == FollowStatus.NONE) {
        Button(onClick, modifier, enabled = !busy, shape = shape, contentPadding = padding) { label(R.string.follow) }
    } else {
        FilledTonalButton(
            onClick,
            modifier,
            enabled = !busy,
            shape = shape,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) { label(if (status == FollowStatus.FOLLOWING) R.string.onboarding_following else R.string.requested) }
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
    inset: Boolean = true,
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
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        ) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = if (inset) Modifier.padding(horizontal = 16.dp) else Modifier,
            ) { content() }
        }
    }
}
