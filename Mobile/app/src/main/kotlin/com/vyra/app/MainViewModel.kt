package com.vyra.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AuthRepository
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.datastore.ThemeChoice
import com.vyra.feature.auth.AuthLink
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MainState(val signedIn: Boolean, val theme: ThemeChoice)

@HiltViewModel
class MainViewModel @Inject constructor(auth: AuthRepository, preferences: AppPreferences) : ViewModel() {

    /** `null` while the saved session loads; the splash screen covers it. */
    val state: StateFlow<MainState?> = combine(auth.isSignedIn, preferences.theme, ::MainState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _link = MutableStateFlow<AuthLink?>(null)
    val link: StateFlow<AuthLink?> = _link.asStateFlow()

    init {
        // Covers sessions that end from elsewhere, such as "sign out everywhere" on another device.
        viewModelScope.launch {
            var wasSignedIn = false
            auth.isSignedIn.collect { signedIn ->
                if (wasSignedIn && !signedIn) auth.clearLocalData()
                wasSignedIn = signedIn
            }
        }
    }

    fun openLink(link: AuthLink) {
        _link.value = link
    }

    fun closeLink() {
        _link.value = null
    }
}
