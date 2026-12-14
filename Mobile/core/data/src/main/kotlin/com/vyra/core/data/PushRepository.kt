package com.vyra.core.data

import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.common.TokenStore
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NewDeviceDto
import com.vyra.core.network.NotificationApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** This phone's address for pushes. Provided by `:core:push`. */
interface PushTokens {
    /** False in builds without a Firebase project. */
    val isAvailable: Boolean

    /** `null` when there is none, for example on a phone without Google Play services. */
    suspend fun current(): String?

    /** Pushes to the old address stop arriving, whatever the server still knows. */
    suspend fun delete()
}

/** The notifications the phone is showing right now. Provided by `:core:push`. */
interface NotificationTray {
    fun clearChat(chatId: String)

    /** Stops a call ringing in the background. */
    fun clearCall(callId: String)

    /** Everything that is also in the app's list of notifications. */
    fun clearActivity()
    fun clearAll()
}

interface PushRepository {
    val isAvailable: Boolean

    /** Tells the server where to reach whoever is signed in. Does nothing if it already knows. */
    suspend fun register()

    /** False when nobody is signed in, or the server may still think the phone is someone else's. */
    suspend fun mayShow(): Boolean

    /** Pushes for the person who signs out must not show any more, even without a connection. */
    suspend fun clear()
}

@Singleton
internal class DefaultPushRepository @Inject constructor(
    private val api: NotificationApi,
    private val caller: ApiCaller,
    private val tokens: PushTokens,
    private val tray: NotificationTray,
    private val session: TokenStore,
    private val preferences: AppPreferences,
    private val config: AppConfig,
    @param:AppScope private val scope: CoroutineScope,
) : PushRepository {
    /** One change of the address at a time, so a new one can't be deleted along with the old one. */
    private val addressLock = Mutex()
    private val readyLock = Mutex()
    private var registered: String? = null
    private var person = 0

    override val isAvailable get() = tokens.isAvailable

    override suspend fun register() = addressLock.withLock {
        val asked = readyLock.withLock { person }
        if (session.current() == null) return
        val token = tokens.current() ?: return
        if (readyLock.withLock { token == registered }) return
        val device = NewDeviceDto(token, "android", config.versionName, Locale.getDefault().toLanguageTag().take(16))
        if (caller.call { api.registerDevice(device) } is Outcome.Success) {
            readyLock.withLock {
                if (asked == person) {
                    registered = token
                    preferences.setPushReady(true)
                }
            }
        }
    }

    override suspend fun mayShow() = preferences.isPushReady.first() && session.current() != null

    override suspend fun clear() {
        val wasReady = readyLock.withLock {
            person++
            registered = null
            preferences.isPushReady.first().also { if (it) preferences.setPushReady(false) }
        }
        tray.clearAll()
        // Takes a connection, so signing out doesn't wait for it. Whoever signs in next does.
        if (wasReady) scope.launch(start = CoroutineStart.UNDISPATCHED) { addressLock.withLock { tokens.delete() } }
    }
}
