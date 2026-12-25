package com.vyra.core.push

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.vyra.core.common.Outcome
import com.vyra.core.data.CallRepository
import com.vyra.core.data.CallStatus
import com.vyra.core.data.CallerState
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
    private val calls: CallRepository,
) {
    suspend fun handle(data: Map<String, String>, isAppVisible: Boolean) {
        when (data["type"]) {
            // Nobody answered, or this person did on another phone.
            CALL_STOPPED -> data["call_id"]?.takeIf(ID::matches)?.let(tray::clearCall)
            // While the app is open, its own connection brings the call.
            CALL -> if (!isAppVisible && push.mayShow()) ring(data)
        }
        if (data["type"] in setOf(CALL, CALL_STOPPED) || !push.mayShow()) return
        // Reminders are nowhere else in the app, so they show even while it's open.
        if (isAppVisible && reminderTarget(data) == null) {
            // The app itself shows what's new: chats over their live connection, the rest at the bell.
            if ("notification_id" in data) notifications.refreshUnread()
        } else {
            tray.show(data)
        }
    }

    private suspend fun ring(data: Map<String, String>) {
        val id = data["call_id"]?.takeIf(ID::matches) ?: return
        // Already in a call: the app declines this one itself.
        if (calls.ongoing.value != null) return
        val video = data["kind"] == "video"
        // A push can come late; ring only if the call still rings for this person.
        val call = (calls.call(id) as? Outcome.Success)?.data
        val me = calls.me()
        val stillRings = call == null ||
            call.status == CallStatus.RINGING && call.people.any { it.user.id == me && it.state == CallerState.INVITED }
        if (!stillRings) return
        val caller = call?.caller?.name ?: data["actor"]?.takeIf(USERNAME::matches) ?: return
        tray.showCall(id, caller, call?.isVideo ?: video)
    }

    private companion object {
        const val CALL = "call"
        const val CALL_STOPPED = "call_ringing_stopped"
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
