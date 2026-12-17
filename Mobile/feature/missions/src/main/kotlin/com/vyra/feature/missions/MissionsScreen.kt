package com.vyra.feature.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.missions), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(16.dp).fillMaxWidth().brand().padding(16.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).background(Color.White.copy(alpha = 0.18f), CircleShape),
        ) { Icon(Icons.Outlined.EmojiEvents, contentDescription = null, tint = Color.White) }
        Column(Modifier.weight(1f)) {
            Text(
                points?.let { pluralStringResource(R.plurals.points, it, it) } ?: stringResource(R.string.points_unknown),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(stringResource(R.string.points_note), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

@Composable
internal fun Heading(text: String, inset: Boolean = true) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        // Inside an already padded column, no side padding of its own.
        modifier = Modifier.padding(horizontal = if (inset) 16.dp else 0.dp).padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun MissionRow(mission: MissionSummary, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CategoryTile(mission.category)
        Column(Modifier.weight(1f)) {
            Text(mission.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                mission.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(missionFacts(mission), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EnrollmentRow(enrollment: Enrollment, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryTile(enrollment.mission.category)
            Column(Modifier.weight(1f)) {
                Text(enrollment.mission.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "${statusText(enrollment)} · " +
                        pluralStringResource(R.plurals.steps_done, enrollment.steps.size, enrollment.doneSteps, enrollment.steps.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        // Lined up under the words, not under the tile.
        Progress(enrollment.percent, Modifier.padding(start = 56.dp))
    }
}

@Composable
internal fun Progress(
    percent: Int,
    modifier: Modifier = Modifier,
    color: Color = VyraColors.Violet,
    track: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    // One plain rounded bar: Material's own splits the filled part from the track and dots the end.
    val fraction = percent.coerceIn(0, 100) / 100f
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(track)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
    ) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(color))
        }
    }
}

/** The category's colour and picture in a rounded square, as Instagram marks kinds of things. */
@Composable
internal fun CategoryTile(category: MissionCategory?) {
    val color = when (category) {
        MissionCategory.CREATE -> Color(0xFFE14BD0)
        MissionCategory.LEARN -> Color(0xFF2F8CFF)
        MissionCategory.LANGUAGE -> Color(0xFF14B88A)
        MissionCategory.COMMUNITY -> Color(0xFFF29B1D)
        MissionCategory.CAREER -> VyraColors.Violet
        null -> MaterialTheme.colorScheme.outline
    }
    val icon = when (category) {
        MissionCategory.CREATE -> Icons.Outlined.Brush
        MissionCategory.LEARN -> Icons.Outlined.School
        MissionCategory.LANGUAGE -> Icons.Outlined.Translate
        MissionCategory.COMMUNITY -> Icons.Outlined.Groups
        MissionCategory.CAREER -> Icons.Outlined.WorkOutline
        null -> Icons.Outlined.Flag
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.18f)),
    ) { Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp)) }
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
