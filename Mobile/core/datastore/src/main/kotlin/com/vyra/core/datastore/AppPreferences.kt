package com.vyra.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val PUSH_READY = booleanPreferencesKey("push_ready")
        val PROMPT_CLOSED = booleanPreferencesKey("notification_prompt_closed")
        val ONBOARDED = stringSetPreferencesKey("onboarded_accounts")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
    }
}
