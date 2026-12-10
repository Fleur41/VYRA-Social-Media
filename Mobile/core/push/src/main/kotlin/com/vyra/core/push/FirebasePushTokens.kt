package com.vyra.core.push

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.vyra.core.data.PushTokens
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.coroutines.resume

internal class FirebasePushTokens @Inject constructor(@param:ApplicationContext private val context: Context) : PushTokens {

    override val isAvailable get() = FirebaseApp.getApps(context).isNotEmpty()

    override suspend fun current(): String? =
        if (isAvailable) FirebaseMessaging.getInstance().token.result() else null

    override suspend fun delete() {
        if (isAvailable) FirebaseMessaging.getInstance().deleteToken().result()
    }

    /** `null` if it failed or takes too long: without Google Play services, or offline. */
    private suspend fun <T> Task<T>.result(): T? = withTimeoutOrNull(TIMEOUT_MS) {
        suspendCancellableCoroutine { waiting ->
            addOnCompleteListener { waiting.resume(if (it.isSuccessful) it.result else null) }
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
