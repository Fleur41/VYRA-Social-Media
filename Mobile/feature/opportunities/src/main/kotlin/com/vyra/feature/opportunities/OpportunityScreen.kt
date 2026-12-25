package com.vyra.feature.opportunities

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Accessible
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Opportunity
import com.vyra.core.data.OpportunityStatus
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.text
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.PersonRow
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpportunityScreen(
    onBack: () -> Unit,
    onUser: (String) -> Unit,
    onCommunity: (String) -> Unit,
    onInterested: (String) -> Unit,
    onEdit: (String) -> Unit,
    onReport: (Opportunity) -> Unit,
    viewModel: OpportunityViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val me by viewModel.me.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val errorText = state.error?.text()
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbar.showSnackbar(errorText)
            viewModel.dismissError()
        }
    }
    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    // Back from the form, the listing may have changed.
    var shown by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (shown) viewModel.load()
        shown = true
        onPauseOrDispose { }
    }
    val opportunity = state.opportunity
    val isMine = opportunity != null && opportunity.organizer.username == me
    var deleting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (opportunity != null) {
                        if (!isMine) SaveButton(opportunity, state.busy, viewModel)
                        ListingMenu(opportunity, isMine, onEdit = { onEdit(opportunity.id) }, onReport = { onReport(opportunity) }, onDelete = { deleting = true })
                    }
                },
            )
        },
        bottomBar = {
            if (opportunity != null) {
                // A thin line above, not a raised panel, as Instagram's bottom actions.
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                    HorizontalDivider()
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        if (isMine) OrganizerActions(opportunity, state.busy, viewModel, onInterested) else Answer(opportunity, state.busy, viewModel)
                    }
                }
            }
        },
    ) { padding ->
        when {
            opportunity == null && state.loadError != null -> ScreenMessage(
                title = stringResource(R.string.listing_failed),
                body = state.loadError!!.text(),
                onRetry = viewModel::load,
                modifier = Modifier.padding(padding),
            )
            opportunity == null -> LoadingRow(Modifier.padding(padding))
            else -> Details(opportunity, onUser, onCommunity, Modifier.padding(padding))
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_listing_question)) },
            text = { Text(stringResource(R.string.delete_listing_body)) },
            confirmButton = {
                TextButton(onClick = { deleting = false; viewModel.delete() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Details(opportunity: Opportunity, onUser: (String) -> Unit, onCommunity: (String) -> Unit, modifier: Modifier) {
    val uris = LocalUriHandler.current
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        KindPill(opportunity.kind)
        Text(
            opportunity.title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        StatusNote(opportunity)
        // When, where and pay together in one rounded box.
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
                .padding(16.dp),
        ) {
            opportunity.startsAt?.let { start ->
                val text = dateText(start, opportunity.zone)
                Fact(Icons.Outlined.Event, opportunity.endsAt?.let { stringResource(R.string.from_to, text, endText(start, it, opportunity.zone)) } ?: text)
            }
            opportunity.applyBy?.let { Fact(Icons.Outlined.HourglassBottom, stringResource(R.string.apply_by, dateText(it, opportunity.zone))) }
            Fact(Icons.Outlined.Place, placeText(opportunity))
            Fact(
                Icons.Outlined.Payments,
                when {
                    !opportunity.isPaid -> stringResource(R.string.unpaid)
                    opportunity.compensation.isBlank() -> stringResource(R.string.paid)
                    else -> stringResource(R.string.paid_with, opportunity.compensation)
                },
            )
            if (opportunity.accessibilityNotes.isNotBlank()) Fact(Icons.Outlined.Accessible, opportunity.accessibilityNotes)
        }
        Text(opportunity.description)
        if (opportunity.topics.isNotEmpty()) Text(opportunity.topics.joinToString("  ") { "#$it" }, color = MaterialTheme.colorScheme.secondary)
        opportunity.link?.let { link ->
            // Where the link goes, before anyone opens it.
            FilledTonalButton(
                onClick = { runCatching { uris.openUri(link) } },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Link, null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.open_link, opportunity.linkDomain ?: link), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider()
        Organizer(opportunity, onUser, onCommunity)
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.safety_notice), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StatusNote(opportunity: Opportunity) {
    val text = when (opportunity.status) {
        OpportunityStatus.OPEN -> return
        OpportunityStatus.CLOSED -> stringResource(R.string.closed_note)
        OpportunityStatus.UNDER_REVIEW -> stringResource(R.string.under_review_note)
        OpportunityStatus.REMOVED -> listOf(stringResource(R.string.removed_note), opportunity.removalReason).filter(String::isNotBlank).joinToString(" ")
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.fillMaxWidth().padding(12.dp))
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text)
    }
}

/** Who is behind the listing, so people can judge it before answering. */
@Composable
private fun Organizer(opportunity: Opportunity, onUser: (String) -> Unit, onCommunity: (String) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    val since = remember(opportunity.organizerSince, locale) {
        DateTimeFormatter.ofPattern("MMMM yyyy", locale).withZone(ZoneId.systemDefault()).format(opportunity.organizerSince)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // "Just now" or "5 min. ago" stands alone, so it isn't put inside a sentence.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.posted_by),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Text(timeAgo(opportunity.createdAt), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().clickable { onUser(opportunity.organizer.username) },
        ) {
            Avatar(opportunity.organizer.avatarUrl, opportunity.organizer.name, 48.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(opportunity.organizer.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    if (opportunity.organizerVerified) VerifiedBadge()
                }
                Text(
                    stringResource(R.string.on_vyra_since, opportunity.organizer.username, since.replaceFirstChar { it.titlecase(locale) }),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        val slug = opportunity.communitySlug
        if (slug != null) {
            Text(
                stringResource(R.string.in_community, opportunity.communityName.orEmpty()),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.clickable { onCommunity(slug) }.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SaveButton(opportunity: Opportunity, busy: Boolean, viewModel: OpportunityViewModel) {
    var asking by rememberSaveable { mutableStateOf(false) }
    // A reminder only makes sense when there's a date to be reminded of.
    val dated = opportunity.startsAt != null || opportunity.applyBy != null
    IconButton(onClick = { if (opportunity.isSaved && !dated) viewModel.unsave() else asking = true }, enabled = !busy) {
        if (opportunity.isSaved) {
            Icon(Icons.Filled.Bookmark, stringResource(if (dated) R.string.saved_listing else R.string.unsave))
        } else {
            Icon(Icons.Filled.BookmarkBorder, stringResource(R.string.save))
        }
    }
    if (asking) {
        var remind by rememberSaveable { mutableStateOf(if (opportunity.isSaved) opportunity.hasReminder else dated) }
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(if (opportunity.isSaved) R.string.saved_listing else R.string.save_question)) },
            text = {
                if (dated) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.toggleable(remind, role = Role.Checkbox) { remind = it },
                    ) {
                        Checkbox(remind, onCheckedChange = null)
                        Text(stringResource(R.string.remind_me), modifier = Modifier.padding(start = 12.dp))
                    }
                } else {
                    Text(stringResource(R.string.save_body))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        if (!opportunity.isSaved || remind != opportunity.hasReminder) viewModel.save(dated && remind)
                    },
                ) { Text(stringResource(if (opportunity.isSaved) R.string.ok else R.string.save)) }
            },
            dismissButton = {
                if (opportunity.isSaved) {
                    TextButton(onClick = { asking = false; viewModel.unsave() }) { Text(stringResource(R.string.unsave)) }
                } else {
                    TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

@Composable
private fun ListingMenu(opportunity: Opportunity, isMine: Boolean, onEdit: () -> Unit, onReport: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (isMine) {
            if (opportunity.status != OpportunityStatus.REMOVED) {
                DropdownMenuItem(text = { Text(stringResource(R.string.edit_listing)) }, onClick = { open = false; onEdit() })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.delete_listing)) }, onClick = { open = false; onDelete() })
        } else {
            DropdownMenuItem(text = { Text(stringResource(R.string.report_listing)) }, onClick = { open = false; onReport() })
        }
    }
}

/** "I'm interested", with a note only the organizer reads. */
@Composable
private fun Answer(opportunity: Opportunity, busy: Boolean, viewModel: OpportunityViewModel) {
    var writing by rememberSaveable { mutableStateOf(false) }
    var withdrawing by rememberSaveable { mutableStateOf(false) }
    when {
        opportunity.hasResponded -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.you_are_interested), modifier = Modifier.weight(1f))
            TextButton(onClick = { withdrawing = true }, enabled = !busy) { Text(stringResource(R.string.withdraw)) }
        }
        opportunity.isOpen -> VyraButton(
            text = stringResource(R.string.interested),
            onClick = { writing = true },
            loading = busy,
            modifier = Modifier.fillMaxWidth(),
        )
        else -> Text(stringResource(R.string.not_taking_answers), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (writing) {
        var note by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { writing = false },
            title = { Text(stringResource(R.string.interested_question)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.interested_body, opportunity.organizer.username))
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(OpportunityViewModel.MAX_NOTE) },
                        label = { Text(stringResource(R.string.note_optional)) },
                        minLines = 3,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { writing = false; viewModel.respond(note) }) { Text(stringResource(R.string.send)) } },
            dismissButton = { TextButton(onClick = { writing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (withdrawing) {
        AlertDialog(
            onDismissRequest = { withdrawing = false },
            title = { Text(stringResource(R.string.withdraw_question)) },
            confirmButton = { TextButton(onClick = { withdrawing = false; viewModel.withdraw() }) { Text(stringResource(R.string.withdraw)) } },
            dismissButton = { TextButton(onClick = { withdrawing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun OrganizerActions(opportunity: Opportunity, busy: Boolean, viewModel: OpportunityViewModel, onInterested: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { onInterested(opportunity.id) }, shape = RoundedCornerShape(10.dp), modifier = Modifier.weight(1f)) {
            Text(pluralStringResource(R.plurals.interested_count, opportunity.responseCount, opportunity.responseCount), fontWeight = FontWeight.SemiBold)
        }
        when (opportunity.status) {
            OpportunityStatus.OPEN -> TextButton(onClick = { viewModel.setOpen(false) }, enabled = !busy) { Text(stringResource(R.string.close_listing)) }
            OpportunityStatus.CLOSED -> TextButton(onClick = { viewModel.setOpen(true) }, enabled = !busy) { Text(stringResource(R.string.reopen_listing)) }
            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterestedScreen(onBack: () -> Unit, onUser: (String) -> Unit, viewModel: InterestedViewModel = hiltViewModel()) {
    val people = viewModel.people.collectAsLazyPagingItems()
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.interested_people), fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "note") {
                Text(
                    stringResource(R.string.interested_private),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(16.dp),
                )
            }
            pagingStatus(people) {
                Text(stringResource(R.string.no_interested), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
            items(people.itemCount, key = people.itemKey { it.user.id }) { index ->
                people[index]?.let { person ->
                    PersonRow(person.user, onClick = { onUser(person.user.username) })
                    if (person.message.isNotBlank()) {
                        Text(person.message, modifier = Modifier.padding(start = 76.dp, end = 16.dp, bottom = 12.dp))
                    }
                    HorizontalDivider()
                }
            }
            pagingFooter(people)
        }
    }
}
