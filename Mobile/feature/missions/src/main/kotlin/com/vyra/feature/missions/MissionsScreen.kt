package com.vyra.feature.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.Enrollment
import com.vyra.core.data.EnrollmentStatus
import com.vyra.core.data.MissionCategory
import com.vyra.core.data.MissionSummary
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionsScreen(
    onBack: () -> Unit,
    onMission: (String) -> Unit,
    onEnrollment: (String) -> Unit,
    viewModel: MissionsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val mine by viewModel.mine.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.missions)) }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        val nothing = mine.isEmpty() && state.suggestions == null && state.more.isEmpty()
        when {
            nothing && state.loading -> LoadingRow(Modifier.padding(padding))
            nothing && state.error != null -> ScreenMessage(
                title = stringResource(R.string.missions_failed),
                body = state.error!!.text(),
                onRetry = viewModel::refresh,
                modifier = Modifier.padding(padding),
            )
            else -> PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "points") { Points(state.points) }
                    state.error?.let { error -> item(key = "error") { RetryRow(error, viewModel::refresh) } }
                    // Finished ones last: what's going on matters most.
                    val ongoing = mine.filter { it.isOngoing }
                    val done = mine.filter { it.status == EnrollmentStatus.COMPLETED }
                    if (ongoing.isNotEmpty() || done.isNotEmpty()) {
                        item(key = "mine") { Heading(stringResource(R.string.your_missions)) }
                        items(ongoing + done, key = { "e-" + it.id }) { EnrollmentRow(it) { onEnrollment(it.id) } }
                    }
                    state.suggestions?.takeIf { it.missions.isNotEmpty() }?.let { suggestions ->
                        item(key = "suggested") {
                            Heading(stringResource(R.string.suggested_for_you))
                            // Why these: the server says whether personal interests were used.
                            Text(
                                stringResource(if (suggestions.isPersonal) R.string.suggested_personal else R.string.suggested_popular),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        items(suggestions.missions, key = { "s-" + it.slug }) { MissionRow(it) { onMission(it.slug) } }
                    }
                    if (state.more.isNotEmpty()) {
                        item(key = "more") { Heading(stringResource(R.string.more_missions)) }
                        items(state.more, key = { "m-" + it.slug }) { MissionRow(it) { onMission(it.slug) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Points(points: Int?) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    points?.let { pluralStringResource(R.plurals.points, it, it) } ?: stringResource(R.string.points_unknown),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.points_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun MissionRow(mission: MissionSummary, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CategoryDot(mission.category)
        Column(Modifier.weight(1f)) {
            Text(mission.title, style = MaterialTheme.typography.titleSmall)
            Text(
                mission.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(missionFacts(mission), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EnrollmentRow(enrollment: Enrollment, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryDot(enrollment.mission.category)
            Column(Modifier.weight(1f)) {
                Text(enrollment.mission.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${statusText(enrollment)} · " +
                        pluralStringResource(R.plurals.steps_done, enrollment.steps.size, enrollment.doneSteps, enrollment.steps.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Progress(enrollment.percent)
    }
}

@Composable
internal fun Progress(
    percent: Int,
    modifier: Modifier = Modifier,
    color: Color = VyraColors.Violet,
    track: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    LinearProgressIndicator(
        progress = { percent / 100f },
        color = color,
        trackColor = track,
        modifier = modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
    )
}

@Composable
internal fun CategoryDot(category: MissionCategory?) {
    val color = when (category) {
        MissionCategory.CREATE -> Color(0xFFE14BD0)
        MissionCategory.LEARN -> Color(0xFF2F8CFF)
        MissionCategory.LANGUAGE -> Color(0xFF14B88A)
        MissionCategory.COMMUNITY -> Color(0xFFF29B1D)
        MissionCategory.CAREER -> VyraColors.Violet
        null -> MaterialTheme.colorScheme.outline
    }
    Surface(color = color, shape = CircleShape, modifier = Modifier.size(12.dp)) {}
}

@Composable
internal fun categoryText(category: MissionCategory?): String? = when (category) {
    MissionCategory.CREATE -> stringResource(R.string.category_create)
    MissionCategory.LEARN -> stringResource(R.string.category_learn)
    MissionCategory.LANGUAGE -> stringResource(R.string.category_language)
    MissionCategory.COMMUNITY -> stringResource(R.string.category_community)
    MissionCategory.CAREER -> stringResource(R.string.category_career)
    null -> null
}

/** "Learn · 10 days · 120 points". */
@Composable
internal fun missionFacts(mission: MissionSummary): String = listOfNotNull(
    categoryText(mission.category),
    pluralStringResource(R.plurals.days, mission.durationDays, mission.durationDays),
    mission.rewardPoints.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.points, it, it) },
).joinToString(" · ")

@Composable
internal fun statusText(enrollment: Enrollment): String = when (enrollment.status) {
    EnrollmentStatus.ACTIVE ->
        stringResource(if (enrollment.isOverdue) R.string.status_overdue else R.string.status_active)
    EnrollmentStatus.PAUSED -> stringResource(R.string.status_paused)
    EnrollmentStatus.COMPLETED -> stringResource(R.string.status_completed)
    EnrollmentStatus.CANCELLED -> stringResource(R.string.status_cancelled)
}

/** Text on the brand colour. */
@Composable
internal fun Modifier.brand() = clip(MaterialTheme.shapes.large).background(VyraColors.Action)
