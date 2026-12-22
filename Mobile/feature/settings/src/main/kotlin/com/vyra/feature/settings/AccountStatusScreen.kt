package com.vyra.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Appeal
import com.vyra.core.data.ModerationRepository
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.ui.AppealForm
import com.vyra.core.ui.DecisionDetails
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.timeAgo
import com.vyra.core.ui.title
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject
import com.vyra.core.ui.R as UiR

@Serializable
data object AccountStatusRoute

data class AccountStatusState(
    /** The decision being appealed. */
    val appealing: String? = null,
    val message: String = "",
    val sending: Boolean = false,
    val error: AppError? = null,
    /** Appeals sent here, by decision, over what the list said. */
    val sent: Map<String, Appeal> = emptyMap(),
)

@HiltViewModel
class AccountStatusViewModel @Inject constructor(private val moderation: ModerationRepository) : ViewModel() {
    val decisions = moderation.decisions().cachedIn(viewModelScope)

    private val _state = MutableStateFlow(AccountStatusState())
    val state: StateFlow<AccountStatusState> = _state.asStateFlow()

    /** One at a time; a different one starts empty. */
    fun startAppeal(id: String) = _state.update { if (it.sending) it else it.copy(appealing = id, message = "", error = null) }

    fun onMessage(value: String) = _state.update { it.copy(message = value.take(ModerationRepository.MAX_APPEAL), error = null) }

    fun send() {
        val form = _state.value
        val id = form.appealing ?: return
        if (form.message.isBlank() || form.sending) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            when (val result = moderation.appeal(id, form.message)) {
                is Outcome.Success -> _state.update { AccountStatusState(sent = it.sent + (id to result.data)) }
                is Outcome.Failure -> _state.update { it.copy(sending = false, error = result.error) }
            }
        }
    }
}

/** What VYRA's moderators decided about this person's account and content, with one appeal for each. */
@Composable
fun AccountStatusScreen(onBack: () -> Unit, viewModel: AccountStatusViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val decisions = viewModel.decisions.collectAsLazyPagingItems()
    SettingsPage(stringResource(R.string.account_status), onBack) { modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            pagingStatus(decisions) {
                Panel {
                    StatusTitle(Icons.Outlined.CheckCircle, stringResource(R.string.account_status_good), VyraColors.Success)
                    Note(stringResource(R.string.account_status_good_body))
                }
            }
            items(decisions.itemCount, key = decisions.itemKey { it.id }) { index ->
                val decision = decisions[index] ?: return@items
                val appeal = state.sent[decision.id] ?: decision.appeal
                Panel {
                    Text(decision.title(), fontWeight = FontWeight.Bold)
                    Note(timeAgo(decision.createdAt))
                    DecisionDetails(decision, appeal)
                    if (decision.canAppeal && appeal == null) {
                        if (state.appealing == decision.id) {
                            AppealForm(state.message, viewModel::onMessage, state.sending, state.error, viewModel::send)
                        } else {
                            OutlinedButton({ viewModel.startAppeal(decision.id) }, Modifier.fillMaxWidth()) {
                                Text(stringResource(UiR.string.appeal_action))
                            }
                        }
                    }
                }
            }
            pagingFooter(decisions)
        }
    }
}
