package com.vyra.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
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

    private companion object {
        val THEME = stringPreferencesKey("theme")
    }
}
