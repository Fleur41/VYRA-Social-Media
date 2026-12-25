package com.vyra.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Call
import com.vyra.core.data.CallRepository
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.Outbox
import com.vyra.core.data.PushRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What reaches the signed-in app by itself, whichever screen is open. */
@HiltViewModel
class LiveViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val chats: ChatRepository,
    private val calls: CallRepository,
    private val notifications: NotificationRepository,
    private val push: PushRepository,
    private val outbox: Outbox,
) : ViewModel() {
    val unreadChats: StateFlow<Int> = chats.unread.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val unreadNotifications: StateFlow<Int> = notifications.unread

    /** Only while the chat connection is open. */
    val incomingCalls: Flow<Call> = calls.incoming

    private val visible = MutableStateFlow(false)

    init {
        // While the app is on screen, and during a call even in the background: the call's setup and its
        // end arrive over this connection.
        viewModelScope.launch {
            combine(visible, calls.ongoing) { shown, call -> shown || call != null }
                .distinctUntilChanged()
                .collectLatest { connect -> if (connect) chats.stayConnected() }
        }
        // At the start, and whenever the phone is online again.
        viewModelScope.launch {
            chats.connections.collect {
                // Your own profile, which chats and calls use to tell you apart from others: it is
                // filled in at sign-in, and this puts it back should the copy on the phone be missing.
                launch { accounts.refresh() }
                launch { push.register() }
                launch { notifications.refreshUnread() }
                // Instead of waiting out the pause after a failed try.
                launch { outbox.resume() }
            }
        }
    }

    fun setVisible(shown: Boolean) {
        visible.value = shown
    }

    fun markRead(notificationId: String) {
        viewModelScope.launch { notifications.markRead(notificationId) }
    }
}
