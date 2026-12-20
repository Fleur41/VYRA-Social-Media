package com.vyra.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Time in the app on [date], by this phone's calendar, and the limits last known for [accountId]. */
data class StoredScreenTime(
    val accountId: String,
    val date: String,
    val seconds: Int = 0,
    val dailyLimit: Int? = null,
    val breakReminder: Int? = null,
    /** The date the person was last told that their limit is reached. */
    val limitShownOn: String? = null,
)

enum class ThemeChoice { DARK, LIGHT, SYSTEM }

/** Choices that belong to this device and stay after signing out. Nothing secret goes here. */
class AppPreferences(private val store: DataStore<Preferences>) {

    val theme: Flow<ThemeChoice> = store.data.map { prefs ->
        ThemeChoice.entries.find { it.name == prefs[THEME] } ?: ThemeChoice.DARK
    }

    suspend fun setTheme(choice: ThemeChoice) {
        store.edit { it[THEME] = choice.name }
    }

    /** Whether the server has confirmed that this phone belongs to whoever is signed in. */
    val isPushReady: Flow<Boolean> = store.data.map { it[PUSH_READY] ?: false }

    suspend fun setPushReady(ready: Boolean) {
        store.edit { it[PUSH_READY] = ready }
    }

    /** "Not now" to the question about notifications. Settings still has them. */
    /** Accounts that finished or skipped onboarding on this phone: only their ids. */
    suspend fun isOnboarded(accountId: String): Boolean = store.data.first()[ONBOARDED]?.contains(accountId) == true

    suspend fun setOnboarded(accountId: String) {
        store.edit { it[ONBOARDED] = it[ONBOARDED].orEmpty() + accountId }
    }

    val isNotificationPromptClosed: Flow<Boolean> = store.data.map { it[PROMPT_CLOSED] ?: false }

    suspend fun closeNotificationPrompt() {
        store.edit { it[PROMPT_CLOSED] = true }
    }

    /** What this phone searched for lately, as the search screen wrote it. Gone on signing out. */
    val recentSearches: Flow<String?> = store.data.map { it[RECENT_SEARCHES] }

    suspend fun setRecentSearches(json: String?) {
        store.edit { if (json == null) it.remove(RECENT_SEARCHES) else it[RECENT_SEARCHES] = json }
    }

    /** Gone on signing out. */
    val screenTime: Flow<StoredScreenTime?> = store.data.map { it.readScreenTime() }

    /** All at once, so time counted meanwhile isn't lost. Returns what is stored after it. */
    suspend fun updateScreenTime(change: (StoredScreenTime?) -> StoredScreenTime?): StoredScreenTime? =
        store.edit { it.writeScreenTime(change(it.readScreenTime())) }.readScreenTime()

    private fun Preferences.readScreenTime(): StoredScreenTime? {
        return StoredScreenTime(
            accountId = this[TIME_ACCOUNT] ?: return null,
            date = this[TIME_DATE] ?: return null,
            seconds = this[TIME_SECONDS] ?: 0,
            dailyLimit = this[TIME_LIMIT],
            breakReminder = this[TIME_BREAK],
            limitShownOn = this[TIME_LIMIT_SHOWN],
        )
    }

    private fun MutablePreferences.writeScreenTime(time: StoredScreenTime?) {
        put(TIME_ACCOUNT, time?.accountId)
        put(TIME_DATE, time?.date)
        put(TIME_SECONDS, time?.seconds)
        put(TIME_LIMIT, time?.dailyLimit)
        put(TIME_BREAK, time?.breakReminder)
        put(TIME_LIMIT_SHOWN, time?.limitShownOn)
    }

    private fun <T> MutablePreferences.put(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }

    private companion object {
        val TIME_ACCOUNT = stringPreferencesKey("time_account")
        val TIME_DATE = stringPreferencesKey("time_date")
        val TIME_SECONDS = intPreferencesKey("time_seconds")
        val TIME_LIMIT = intPreferencesKey("time_limit")
        val TIME_BREAK = intPreferencesKey("time_break")
        val TIME_LIMIT_SHOWN = stringPreferencesKey("time_limit_shown")
        val THEME = stringPreferencesKey("theme")
        val PUSH_READY = booleanPreferencesKey("push_ready")
        val PROMPT_CLOSED = booleanPreferencesKey("notification_prompt_closed")
        val ONBOARDED = stringSetPreferencesKey("onboarded_accounts")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
    }
}
