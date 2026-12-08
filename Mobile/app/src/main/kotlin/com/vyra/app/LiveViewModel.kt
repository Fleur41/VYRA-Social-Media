package com.vyra.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** What reaches the signed-in app by itself, whichever screen is open. */
@HiltViewModel
class LiveViewModel @Inject constructor(private val chats: ChatRepository) : ViewModel() {
    val unread: StateFlow<Int> = chats.unread.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    suspend fun stayConnected() = chats.stayConnected()
}
