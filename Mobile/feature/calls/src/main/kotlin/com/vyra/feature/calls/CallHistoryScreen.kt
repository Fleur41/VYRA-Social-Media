package com.vyra.feature.calls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.Call
import com.vyra.core.data.CallRepository
import com.vyra.core.data.CallStatus
import com.vyra.core.data.CallerState
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object CallHistoryRoute

/** How a past call went, for the person looking. */
enum class CallOutcome { OUTGOING, NOT_ANSWERED, INCOMING, MISSED, DECLINED }

/** [me]: this person's id. */
fun Call.outcomeFor(me: String?): CallOutcome {
    if (caller?.id == me) {
        return if (status == CallStatus.MISSED || status == CallStatus.DECLINED) CallOutcome.NOT_ANSWERED else CallOutcome.OUTGOING
    }
    return when (people.find { it.user.id == me }?.state) {
        CallerState.DECLINED -> CallOutcome.DECLINED
        // Still "invited" once it's over: it was never answered.
        CallerState.INVITED -> if (status.isLive) CallOutcome.INCOMING else CallOutcome.MISSED
        else -> CallOutcome.INCOMING
    }
}

@HiltViewModel
class CallHistoryViewModel @Inject constructor(private val calls: CallRepository) : ViewModel() {
    val history: Flow<PagingData<Call>> = calls.history().cachedIn(viewModelScope)

    suspend fun me() = calls.me()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryScreen(
    onBack: () -> Unit,
    onChat: (String) -> Unit,
    onCall: (chatId: String, video: Boolean) -> Unit,
    viewModel: CallHistoryViewModel = hiltViewModel(),
) {
    val calls = viewModel.history.collectAsLazyPagingItems()
    val me by produceState<String?>(null) { value = viewModel.me() }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(onBack) },
                title = { Text(stringResource(R.string.call_history), fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            pagingStatus(calls) {
                ScreenMessage(stringResource(R.string.call_history_empty), stringResource(R.string.call_history_empty_body))
            }
            items(calls.itemCount, key = calls.itemKey { it.id }) { index ->
                calls[index]?.let { call -> PastCall(call, me, onChat, onCall) }
            }
            pagingFooter(calls)
        }
    }
}

@Composable
private fun PastCall(call: Call, me: String?, onChat: (String) -> Unit, onCall: (String, Boolean) -> Unit) {
    val others = call.people.filter { it.user.id != me }
    val first = others.firstOrNull()?.user
    val outcome = call.outcomeFor(me)
    val missed = outcome == CallOutcome.MISSED
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable { onChat(call.chatId) }.padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (first != null) Avatar(first.avatarUrl, first.name, 52.dp)
        Column(Modifier.weight(1f)) {
            val name = first?.name.orEmpty()
            Text(
                if (others.size <= 1) name else (others.size - 1).let { pluralStringResource(R.plurals.call_and_others, it, name, it) },
                color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    when (outcome) {
                        CallOutcome.OUTGOING, CallOutcome.NOT_ANSWERED -> Icons.AutoMirrored.Filled.CallMade
                        CallOutcome.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
                        CallOutcome.MISSED, CallOutcome.DECLINED -> Icons.AutoMirrored.Filled.CallMissed
                    },
                    contentDescription = null,
                    tint = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                val what = stringResource(
                    when (outcome) {
                        CallOutcome.OUTGOING -> R.string.call_history_outgoing
                        CallOutcome.NOT_ANSWERED -> R.string.call_history_not_answered
                        CallOutcome.INCOMING -> R.string.call_history_incoming
                        CallOutcome.MISSED -> R.string.call_history_missed
                        CallOutcome.DECLINED -> R.string.call_history_declined
                    },
                )
                val length = call.durationSeconds?.let { "%d:%02d".format(it / 60, it % 60) }
                Text(
                    listOfNotNull(what, length, timeAgo(call.createdAt)).joinToString(" · "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = { onCall(call.chatId, call.isVideo) }) {
            Icon(
                if (call.isVideo) Icons.Outlined.Videocam else Icons.Outlined.Call,
                contentDescription = stringResource(if (call.isVideo) R.string.call_back_video else R.string.call_back_voice),
            )
        }
    }
}
