package com.vyra.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.common.AppLanguage
import com.vyra.core.data.Destination
import com.vyra.core.datastore.ThemeChoice
import com.vyra.core.designsystem.LocalReconnects
import com.vyra.core.designsystem.VyraTheme
import com.vyra.core.network.NetworkMonitor
import com.vyra.core.push.OpenedNotification
import com.vyra.core.push.openedNotification
import com.vyra.feature.auth.AuthLink
import com.vyra.feature.auth.AuthLinkScreen
import com.vyra.feature.auth.AuthNavHost
import com.vyra.feature.auth.GoogleSignIn
import com.vyra.feature.onboarding.OnboardingGate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var google: GoogleSignIn
    @Inject lateinit var network: NetworkMonitor

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { viewModel.state.value == null }
        // After a rotation the intent is the same one, and its link was already handled.
        if (savedInstanceState == null) handle(intent)

        setContent {
            val state = viewModel.state.collectAsStateWithLifecycle().value ?: return@setContent
            val link by viewModel.link.collectAsStateWithLifecycle()
            val online by network.online.collectAsStateWithLifecycle()
            val dark = when (state.theme) {
                ThemeChoice.DARK -> true
                ThemeChoice.LIGHT -> false
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            VyraTheme(dark) {
                CompositionLocalProvider(LocalReconnects provides rememberReconnects(online)) {
                    WithOfflineBar(online) {
                        val open = link
                        when {
                            open != null -> AuthLinkScreen(open, onClose = viewModel::closeLink)
                            state.signedIn -> OnboardingGate {
                                val opened by viewModel.opened.collectAsStateWithLifecycle()
                                MainScreen(opened, viewModel::onOpened)
                            }
                            else -> AuthNavHost(google)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        // Opened again from the list of recent apps, the intent is an old one.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.openedNotification()?.let(viewModel::open)
        val uri = intent.data?.takeIf { it.isHierarchical } ?: return
        // A post someone shared from VYRA: vyra://posts/{id}. Whether it can be seen is up to the server.
        if (uri.scheme == "vyra" && uri.host == "posts") {
            uri.pathSegments.singleOrNull()?.takeIf { POST_ID.matches(it) }?.let { id ->
                viewModel.open(OpenedNotification(Destination.Post(id), id = null))
            }
            return
        }
        // A profile shared from VYRA: vyra://users/{username}.
        if (uri.scheme == "vyra" && uri.host == "users") {
            uri.pathSegments.singleOrNull()?.lowercase()?.takeIf { USERNAME.matches(it) }?.let { username ->
                viewModel.open(OpenedNotification(Destination.Person(username), id = null))
            }
            return
        }
        AuthLink.parse(uri.host, uri.path, uri::getQueryParameter)?.let(viewModel::openLink)
    }
}

private val POST_ID = Regex("[0-9a-fA-F-]{36}")

/** As the server allows them. */
private val USERNAME = Regex("[a-z0-9._]{3,30}")
