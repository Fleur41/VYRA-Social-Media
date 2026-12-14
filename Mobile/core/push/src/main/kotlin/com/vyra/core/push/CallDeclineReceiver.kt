package com.vyra.core.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vyra.core.common.AppScope
import com.vyra.core.data.CallRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** "Decline" on a call ringing while the app is closed: the ringing stops at once, then the server hears. */
@AndroidEntryPoint
internal class CallDeclineReceiver : BroadcastReceiver() {
    @Inject lateinit var calls: CallRepository

    @Inject lateinit var tray: AndroidNotificationTray

    @Inject @AppScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(CALL_ID)?.takeIf(ID::matches) ?: return
        tray.clearCall(id)
        val pending = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(LIMIT_MS) { calls.decline(id) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val CALL_ID = "vyra.call_id"

        // Android gives a receiver about 10 seconds.
        private const val LIMIT_MS = 8_000L
    }
}
