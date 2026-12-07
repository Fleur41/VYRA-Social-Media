package com.vyra.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.feature.profile.ProfileScreen
import com.vyra.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable private data object HomeTab
@Serializable private data object ReelsTab
@Serializable private data object ChatTab
@Serializable private data object AuriTab
@Serializable private data object SearchTab
@Serializable private data object ProfileTab
@Serializable private data object ProfileRoute
@Serializable private data object SettingsRoute

private enum class Tab(val route: Any, @StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME(HomeTab, R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home),
    REELS(ReelsTab, R.string.tab_reels, Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
    CHAT(ChatTab, R.string.tab_chat, Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    AURI(AuriTab, R.string.tab_auri, Icons.Outlined.AutoAwesome, Icons.Filled.AutoAwesome),
    SEARCH(SearchTab, R.string.tab_search, Icons.Outlined.Search, Icons.Filled.Search),
    PROFILE(ProfileTab, R.string.tab_profile, Icons.Outlined.Person, Icons.Filled.Person),
}

/** The signed-in app: the six tabs from the design, each with its own back stack. */
@Composable
fun MainScreen() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.forEach { tab ->
                    val selected = entry?.destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null) },
                        label = {
                            Text(
                                stringResource(tab.label),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = HomeTab, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable<HomeTab> { NotBuiltYet(R.string.tab_home) }
            composable<ReelsTab> { NotBuiltYet(R.string.tab_reels) }
            composable<ChatTab> { NotBuiltYet(R.string.tab_chat) }
            composable<AuriTab> { NotBuiltYet(R.string.tab_auri) }
            composable<SearchTab> { NotBuiltYet(R.string.tab_search) }
            navigation<ProfileTab>(startDestination = ProfileRoute) {
                composable<ProfileRoute> { ProfileScreen(onSettings = { nav.navigate(SettingsRoute) }) }
                composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}

@Composable
private fun NotBuiltYet(@StringRes name: Int) {
    ScreenMessage(
        title = stringResource(R.string.not_built_title, stringResource(name)),
        body = stringResource(R.string.not_built_body),
    )
}
