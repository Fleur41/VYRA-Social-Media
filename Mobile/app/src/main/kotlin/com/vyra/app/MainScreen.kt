package com.vyra.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vyra.core.data.PeopleList
import com.vyra.core.data.Post
import com.vyra.core.data.ReportTarget
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraTheme
import com.vyra.feature.create.CreateScreen
import com.vyra.feature.create.CreateSheet
import com.vyra.feature.create.NewReelScreen
import com.vyra.feature.create.NewStoryScreen
import com.vyra.feature.explore.SearchScreen
import com.vyra.feature.home.HomeScreen
import com.vyra.feature.posts.PostRoute
import com.vyra.feature.posts.PostScreen
import com.vyra.feature.profile.EditProfileScreen
import com.vyra.feature.profile.OwnProfileScreen
import com.vyra.feature.profile.PeopleRoute
import com.vyra.feature.profile.PeopleScreen
import com.vyra.feature.profile.UserProfileScreen
import com.vyra.feature.profile.UserRoute
import com.vyra.feature.reels.ReelsScreen
import com.vyra.feature.safety.ReportRoute
import com.vyra.feature.safety.ReportScreen
import com.vyra.feature.settings.SettingsScreen
import com.vyra.feature.stories.StoriesRoute
import com.vyra.feature.stories.StoriesScreen
import com.vyra.feature.stories.StoryTray
import kotlinx.serialization.Serializable

@Serializable private data object HomeTab
@Serializable private data object ReelsTab
@Serializable private data object ChatTab
@Serializable private data object AuriTab
@Serializable private data object SearchTab
@Serializable private data object ProfileTab
@Serializable private data object SettingsRoute
@Serializable private data object CreateRoute
@Serializable private data object NewStoryRoute
@Serializable private data object NewReelRoute
@Serializable private data object EditProfileRoute

private enum class Tab(val route: Any, @StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME(HomeTab, R.string.tab_home, Icons.Outlined.Home, Icons.Filled.Home),
    REELS(ReelsTab, R.string.tab_reels, Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
    CHAT(ChatTab, R.string.tab_chat, Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    AURI(AuriTab, R.string.tab_auri, Icons.Outlined.AutoAwesome, Icons.Filled.AutoAwesome),
    SEARCH(SearchTab, R.string.tab_search, Icons.Outlined.Search, Icons.Filled.Search),
    PROFILE(ProfileTab, R.string.tab_profile, Icons.Outlined.Person, Icons.Filled.Person),
}

/** The signed-in app: the six tabs from the design, and the screens that open on top of them. */
@Composable
fun MainScreen() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    // Screens with their own bar at the bottom, or a form to finish, use the whole height.
    val showTabs = entry?.destination?.let { screen ->
        !screen.hasRoute<PostRoute>() && !screen.hasRoute<CreateRoute>() &&
            !screen.hasRoute<NewStoryRoute>() && !screen.hasRoute<NewReelRoute>() && !screen.hasRoute<StoriesRoute>() &&
            !screen.hasRoute<EditProfileRoute>() && !screen.hasRoute<ReportRoute>()
    } ?: true
    val onReels = entry?.destination?.hasRoute<ReelsTab>() == true
    var creating by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        bottomBar = {
            when {
                // Reels are dark in both themes, so the tabs under them are too.
                showTabs && onReels -> VyraTheme(dark = true) { TabBar(nav, entry) }
                showTabs -> TabBar(nav, entry)
            }
        },
    ) { padding ->
        val onUser = { username: String -> nav.navigate(UserRoute(username)) { launchSingleTop = true } }
        val onPost = { id: String -> nav.navigate(PostRoute(id)) }
        val onPeople = { list: PeopleList, username: String -> nav.navigate(PeopleRoute(list, username)) }
        val onBack: () -> Unit = { nav.popBackStack() }
        val onReport = { target: ReportTarget, id: String, username: String ->
            nav.navigate(ReportRoute(target, id, username)) { launchSingleTop = true }
        }
        val onReportPost = { post: Post -> onReport(ReportTarget.POST, post.id, post.author.username) }
        // Without the tabs, the screen itself keeps clear of the system bars.
        val insets = when {
            !showTabs -> Modifier
            // A reel also fills the space behind the clock.
            onReels -> PaddingValues(bottom = padding.calculateBottomPadding())
                .let { Modifier.padding(it).consumeWindowInsets(it) }
            else -> Modifier.padding(padding).consumeWindowInsets(padding)
        }
        val onNewStory = { nav.navigate(NewStoryRoute) { launchSingleTop = true } }
        val onNewReel = { nav.navigate(NewReelRoute) { launchSingleTop = true } }
        NavHost(nav, startDestination = HomeTab, modifier = insets) {
            composable<HomeTab> {
                HomeScreen(
                    onCreate = { creating = true },
                    onPost = onPost,
                    onUser = onUser,
                    onFindPeople = { nav.openTab(Tab.SEARCH) },
                    onReport = onReportPost,
                    storyTray = {
                        StoryTray(
                            onOpen = { nav.navigate(StoriesRoute(it)) { launchSingleTop = true } },
                            onCreate = onNewStory,
                        )
                    },
                )
            }
            composable<ReelsTab> { ReelsScreen(onNewReel, onPost, onUser, onReportPost) }
            composable<ChatTab> { NotBuiltYet(R.string.tab_chat) }
            composable<AuriTab> { NotBuiltYet(R.string.tab_auri) }
            composable<SearchTab> { SearchScreen(onUser) }
            composable<ProfileTab> {
                OwnProfileScreen(
                    onSettings = { nav.navigate(SettingsRoute) },
                    onEdit = { nav.navigate(EditProfileRoute) { launchSingleTop = true } },
                    onPost = onPost,
                    onPeople = onPeople,
                )
            }
            composable<SettingsRoute> { SettingsScreen(onBack, onBlocked = { onPeople(PeopleList.BLOCKED, "") }) }
            composable<CreateRoute> { CreateScreen(onClose = onBack) }
            composable<NewStoryRoute> { NewStoryScreen(onClose = onBack) }
            composable<NewReelRoute> { NewReelScreen(onClose = onBack) }
            composable<StoriesRoute> {
                StoriesScreen(
                    onClose = onBack,
                    onUser = onUser,
                    onReport = { onReport(ReportTarget.STORY, it.id, it.author.username) },
                )
            }
            composable<EditProfileRoute> { EditProfileScreen(onClose = onBack) }
            composable<PostRoute> {
                PostScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onPost = onPost,
                    onReportPost = onReportPost,
                    onReportComment = { onReport(ReportTarget.COMMENT, it.id, it.author.username) },
                )
            }
            composable<UserRoute> {
                UserProfileScreen(onBack, onPost, onPeople, onReport = { onReport(ReportTarget.USER, it, it) })
            }
            composable<ReportRoute> { ReportScreen(onBack) }
            composable<PeopleRoute> { PeopleScreen(onBack, onUser) }
        }
        if (creating) {
            val choose = { open: () -> Unit ->
                {
                    creating = false
                    open()
                }
            }
            CreateSheet(
                onPost = choose { nav.navigate(CreateRoute) { launchSingleTop = true } },
                onStory = choose(onNewStory),
                onReel = choose(onNewReel),
                onDismiss = { creating = false },
            )
        }
    }
}

@Composable
private fun TabBar(nav: NavController, entry: NavBackStackEntry?) {
    // Below an open screen there is Home and at most one other tab: that one is selected.
    val current = remember(entry) {
        Tab.entries.lastOrNull { tab -> runCatching { nav.getBackStackEntry(tab.route) }.isSuccess } ?: Tab.HOME
    }
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Tab.entries.forEach { tab ->
            val selected = tab == current
            NavigationBarItem(
                selected = selected,
                // Pressing the open tab goes back to its first screen.
                onClick = { if (selected) nav.popBackStack(tab.route, inclusive = false) else nav.openTab(tab) },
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
}

private fun NavController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun NotBuiltYet(@StringRes name: Int) {
    ScreenMessage(
        title = stringResource(R.string.not_built_title, stringResource(name)),
        body = stringResource(R.string.not_built_body),
    )
}
