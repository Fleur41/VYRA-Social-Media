package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NotificationApi
import com.vyra.core.network.Paths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** What other people did: follows, likes, comments and so on. Never saved on the phone. */
interface NotificationRepository {
    val unread: StateFlow<Int>

    suspend fun refreshUnread(): Outcome<Unit>
    fun notifications(): Flow<PagingData<AppNotification>>
    suspend fun markRead(id: String): Outcome<Unit>
    suspend fun markAllRead(): Outcome<Unit>

    /** Forgets everything when someone signs out. */
    fun clear()
}

@Singleton
internal class DefaultNotificationRepository @Inject constructor(
    private val api: NotificationApi,
    private val caller: ApiCaller,
    private val tray: NotificationTray,
) : NotificationRepository {
    private val _unread = MutableStateFlow(0)
    override val unread: StateFlow<Int> = _unread.asStateFlow()

    // Goes up whenever the number changes by itself, so an older answer can't bring the old one back.
    @Volatile private var version = 0

    override suspend fun refreshUnread(): Outcome<Unit> {
        val asked = version
        return caller.call { api.unreadCount() }.map { if (asked == version) _unread.value = it.unread }
    }

    override fun notifications() = apiPager(caller, Paths.NOTIFICATIONS, api::notifications) { it.toNotification() }

    override suspend fun markRead(id: String): Outcome<Unit> =
        when (val result = caller.call { api.markRead(id) }) {
            is Outcome.Success -> refreshUnread()
            is Outcome.Failure -> result
        }

    override suspend fun markAllRead() = caller.call { api.markAllRead() }.map {
        clear()
        tray.clearActivity()
    }

    override fun clear() {
        version++
        _unread.value = 0
    }
}
