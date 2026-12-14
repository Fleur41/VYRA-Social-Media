package com.vyra.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.Call
import com.vyra.core.data.CallRepository
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.PushRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What reaches the signed-in app by itself, whichever screen is open. */
@HiltViewModel
class LiveViewModel @Inject constructor(
    private val chats: ChatRepository,
    calls: CallRepository,
    private val notifications: NotificationRepository,
    private val push: PushRepository,
) : ViewModel() {
    val unreadChats: StateFlow<Int> = chats.unread.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val unreadNotifications: StateFlow<Int> = notifications.unread

    /** Only while the chat connection is open. */
    val incomingCalls: Flow<Call> = calls.incoming

    init {
        // At the start, and whenever the phone is online again.
        viewModelScope.launch {
            chats.connections.collect {
                launch { push.register() }
                launch { notifications.refreshUnread() }
            }
        }
    }

    suspend fun stayConnected() = chats.stayConnected()

    fun markRead(notificationId: String) {
        viewModelScope.launch { notifications.markRead(notificationId) }
    }
}
