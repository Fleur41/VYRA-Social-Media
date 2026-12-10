package com.vyra.core.push

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.vyra.core.data.NotificationRepository
import com.vyra.core.data.PushRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

internal class PushHandler @Inject constructor(
    private val push: PushRepository,
    private val notifications: NotificationRepository,
    private val tray: AndroidNotificationTray,
) {
    suspend fun handle(data: Map<String, String>, isAppVisible: Boolean) {
        // Calls can't be answered in the app yet, so ringing would only confuse.
        if (data["type"] == "call" || !push.mayShow()) return
        if (isAppVisible) {
            // The app itself shows what's new: chats over their live connection, the rest at the bell.
            if ("notification_id" in data) notifications.refreshUnread()
        } else {
            tray.show(data)
        }
    }
}

/** Android allows about 20 seconds for each call, on a background thread. */
@AndroidEntryPoint
internal class PushService : FirebaseMessagingService() {
    @Inject lateinit var handler: PushHandler

    @Inject lateinit var push: PushRepository

    override fun onMessageReceived(message: RemoteMessage) {
        val visible = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        finish { handler.handle(message.data, visible) }
    }

    override fun onNewToken(token: String) = finish { push.register() }

    private fun finish(work: suspend () -> Unit) {
        runBlocking { withTimeoutOrNull(LIMIT_MS) { work() } }
    }

    private companion object {
        const val LIMIT_MS = 18_000L
    }
}
