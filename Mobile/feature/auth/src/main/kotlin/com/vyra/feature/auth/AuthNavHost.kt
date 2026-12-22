package com.vyra.feature.auth

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable

@Serializable private data object Welcome
@Serializable private data object SignIn
@Serializable private data object SignUp
@Serializable private data object TwoFactor
@Serializable private data object Reset
@Serializable private data object Suspended

/** Every screen for people who aren't signed in. The app leaves it once there is a session. */
@Composable
fun AuthNavHost(google: GoogleSignIn) {
    val nav = rememberNavController()
    val onNext: (NextStep) -> Unit = { step ->
        when (step) {
            NextStep.TWO_FACTOR -> nav.navigate(TwoFactor)
            NextStep.SIGN_UP -> nav.navigate(SignUp)
            NextStep.SUSPENDED -> nav.navigate(Suspended)
        }
    }
    NavHost(nav, startDestination = Welcome) {
        composable<Welcome> {
            WelcomeScreen(
                onSignIn = { nav.navigate(SignIn) },
                onCreateAccount = { nav.navigate(SignUp) },
                onNext = onNext,
                google = google,
            )
        }
        composable<SignIn> {
            SignInScreen(
                onBack = { nav.popBackStack() },
                onForgotPassword = { nav.navigate(Reset) },
                // Swapping one form for the other, so Back still goes to the welcome screen.
                onCreateAccount = { nav.navigate(SignUp) { popUpTo(Welcome) } },
                onNext = onNext,
            )
        }
        composable<SignUp> {
            SignUpScreen(onBack = { nav.popBackStack() }, onSignIn = { nav.navigate(SignIn) { popUpTo(Welcome) } })
        }
        composable<TwoFactor> { TwoFactorScreen(onBack = { nav.popBackStack() }) }
        composable<Suspended> { SuspendedScreen(onBack = { nav.popBackStack() }) }
        composable<Reset> { ResetScreen(onBack = { nav.popBackStack() }) }
    }
}
