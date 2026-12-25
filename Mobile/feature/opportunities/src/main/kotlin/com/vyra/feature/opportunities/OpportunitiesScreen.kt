package com.vyra.feature.opportunities

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.LocationType
import com.vyra.core.data.Opportunity
import com.vyra.core.data.OpportunityKind
import com.vyra.core.data.OpportunityStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpportunitiesScreen(
    onBack: () -> Unit,
    onOpportunity: (String) -> Unit,
    onNew: () -> Unit,
    viewModel: OpportunitiesViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val kind by viewModel.kind.collectAsStateWithLifecycle()
    val discover = viewModel.discover.collectAsLazyPagingItems()
    val saved = viewModel.saved.collectAsLazyPagingItems()
    val mine = viewModel.mine.collectAsLazyPagingItems()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Back from a listing, it may be saved, answered or closed. The screen is composed again on the way
    // back, so only saved state knows it was shown before.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) viewModel.refresh()
        shown = true
        onPauseOrDispose { }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.opportunities), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
                actions = { IconButton(onClick = onNew) { Icon(Icons.Filled.Add, stringResource(R.string.new_listing)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_discover)) })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_saved)) })
                Tab(tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.tab_yours)) })
            }
            when (tab) {
                0 -> {
                    SearchField(query, viewModel::onQuery, stringResource(R.string.search_opportunities))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                    ) {
                        OpportunityKind.entries.forEach { option ->
                            FilterChip(
                                selected = kind == option,
                                onClick = { viewModel.onKind(option) },
                                label = { Text(stringResource(option.label)) },
                            )
                        }
                    }
                    OpportunityList(discover, onOpportunity, showStatus = false) {
                        stringResource(if (query.isBlank() && kind == null) R.string.no_opportunities else R.string.no_opportunities_found)
                    }
                }
                1 -> OpportunityList(saved, onOpportunity, showStatus = true) { stringResource(R.string.no_saved) }
                else -> OpportunityList(mine, onOpportunity, showStatus = true) { stringResource(R.string.no_listings_yours) }
            }
        }
    }
}

@Composable
private fun OpportunityList(
    items: LazyPagingItems<Opportunity>,
    onOpportunity: (String) -> Unit,
    showStatus: Boolean,
    empty: @Composable () -> String,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        pagingStatus(items) {
            Text(empty(), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(24.dp))
        }
        items(items.itemCount, key = items.itemKey { it.id }) { index ->
            items[index]?.let { OpportunityRow(it, showStatus) { onOpportunity(it.id) } }
        }
        pagingFooter(items)
    }
}

@Composable
private fun OpportunityRow(opportunity: Opportunity, showStatus: Boolean, onClick: () -> Unit) {
    // Who posted it first, as Instagram leads with the person.
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Avatar(opportunity.organizer.avatarUrl, opportunity.organizer.name, 48.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindPill(opportunity.kind)
                if (showStatus && opportunity.status != OpportunityStatus.OPEN) {
                    Text(stringResource(opportunity.status.label), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(opportunity.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                summary(opportunity),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
            )
        }
        if (opportunity.isSaved) Icon(Icons.Filled.Bookmark, stringResource(R.string.saved))
    }
}

/** The kind of listing, as a small rounded label. */
@Composable
internal fun KindPill(kind: OpportunityKind?) {
    Text(
        kindText(kind),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A filled, rounded search box, as on Instagram. */
@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, hint: String) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { contentDescription = hint },
        decorationBox = { field ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp))
                    .padding(start = 12.dp),
            ) {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, stringResource(R.string.clear_search)) }
                }
            }
        },
    )
}

/** "Sat 13 Dec 2026, 06:00 · Nairobi · Paid · by @ben". */
@Composable
private fun summary(opportunity: Opportunity): String = listOfNotNull(
    opportunity.startsAt?.let { dateText(it, opportunity.zone) }
        ?: opportunity.applyBy?.let { stringResource(R.string.apply_by_short, dateText(it, opportunity.zone)) },
    placeText(opportunity),
    stringResource(R.string.paid).takeIf { opportunity.isPaid },
    stringResource(R.string.by_organizer, opportunity.organizer.username),
).joinToString(" · ")

@Composable
internal fun placeText(opportunity: Opportunity): String = when (opportunity.locationType) {
    LocationType.REMOTE -> stringResource(R.string.remote)
    LocationType.IN_PERSON -> opportunity.locationText
    LocationType.HYBRID -> stringResource(R.string.hybrid_in, opportunity.locationText)
}

/** In the listing's own time zone, which is said when it isn't the phone's. */
@Composable
internal fun dateText(time: Instant, zone: ZoneId): String {
    val locale = LocalLocale.current.platformLocale
    return remember(time, zone, locale) {
        val text = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(time.atZone(zone))
        if (zone.normalized() == ZoneId.systemDefault().normalized()) text else "$text (${zone.id})"
    }
}

/** Only the time when it ends the day it starts, there. */
@Composable
internal fun endText(start: Instant, end: Instant, zone: ZoneId): String {
    if (start.atZone(zone).toLocalDate() != end.atZone(zone).toLocalDate()) return dateText(end, zone)
    val locale = LocalLocale.current.platformLocale
    return remember(end, zone, locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(end.atZone(zone)) }
}

@Composable
internal fun kindText(kind: OpportunityKind?): String = kind?.let { stringResource(it.label) } ?: stringResource(R.string.kind_other)

@get:StringRes
internal val OpportunityKind.label
    get() = when (this) {
        OpportunityKind.COLLABORATION -> R.string.kind_collaboration
        OpportunityKind.PROJECT -> R.string.kind_project
        OpportunityKind.LEARNING -> R.string.kind_learning
        OpportunityKind.EVENT -> R.string.kind_event
        OpportunityKind.CREATOR_PARTNERSHIP -> R.string.kind_creator_partnership
        OpportunityKind.VOLUNTEER -> R.string.kind_volunteer
    }

@get:StringRes
internal val OpportunityStatus.label
    get() = when (this) {
        OpportunityStatus.OPEN -> R.string.status_open
        OpportunityStatus.CLOSED -> R.string.status_closed
        OpportunityStatus.UNDER_REVIEW -> R.string.status_under_review
        OpportunityStatus.REMOVED -> R.string.status_removed
    }

@get:StringRes
internal val LocationType.label
    get() = when (this) {
        LocationType.REMOTE -> R.string.remote
        LocationType.IN_PERSON -> R.string.in_person
        LocationType.HYBRID -> R.string.hybrid
    }
