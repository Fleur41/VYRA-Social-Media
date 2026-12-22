package com.vyra.feature.auth

import com.vyra.core.data.GoogleCredential
import com.vyra.core.data.SignInResult
import dagger.hilt.android.scopes.ActivityRetainedScoped
import javax.inject.Inject

/**
 * Secrets handed from one sign-in screen to the next. They stay in memory instead of navigation
 * arguments, which Android writes to disk.
 */
@ActivityRetainedScoped
class PendingAuth @Inject constructor() {
    var challenge: String? = null
    var google: GoogleSignUp? = null

    /** From [SignInResult.Suspended]. */
    var suspension: String? = null

    data class GoogleSignUp(val credential: GoogleCredential, val prefill: SignInResult.SignUpNeeded)

    fun clear() {
        challenge = null
        google = null
        suspension = null
    }
}

/** Where to go after the server's answer. Being signed in needs no step: the app switches by itself. */
enum class NextStep { TWO_FACTOR, SIGN_UP, SUSPENDED }
