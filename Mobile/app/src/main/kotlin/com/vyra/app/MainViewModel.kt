package com.vyra.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.data.AuthRepository
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.datastore.ThemeChoice
import com.vyra.core.push.OpenedNotification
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

    private val _opened = MutableStateFlow<OpenedNotification?>(null)

    /** The notification that was tapped, until its screen is open. */
    val opened: StateFlow<OpenedNotification?> = _opened.asStateFlow()

    init {
        // Covers sessions that end from elsewhere, such as "sign out everywhere" on another device.
        viewModelScope.launch {
            var wasSignedIn = false
            auth.isSignedIn.collect { signedIn ->
                if (wasSignedIn && !signedIn) auth.clearLocalData()
                // It was for whoever was signed in before.
                if (!signedIn) onOpened()
                wasSignedIn = signedIn
            }
        }
    }

    fun open(notification: OpenedNotification) {
        _opened.value = notification
    }

    fun onOpened() {
        _opened.value = null
    }

    fun openLink(link: AuthLink) {
        _link.value = link
    }

    fun closeLink() {
        _link.value = null
    }
}
