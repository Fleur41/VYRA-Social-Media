package com.vyra.app

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.Destination
import com.vyra.core.data.PeopleList
import com.vyra.core.data.Post
import com.vyra.core.data.ReportTarget
import com.vyra.core.data.ViewSource
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.designsystem.VyraTheme
import com.vyra.core.push.OpenedNotification
import com.vyra.feature.auri.AuriScreen
import com.vyra.feature.calls.CallHistoryRoute
import com.vyra.feature.calls.CallHistoryScreen
import com.vyra.feature.calls.CallRoute
import com.vyra.feature.calls.CallScreen
import com.vyra.feature.chat.ChatRequestsScreen
import com.vyra.feature.chat.AddPeopleRoute
import com.vyra.feature.chat.AddPeopleScreen
import com.vyra.feature.chat.ChatRoute
import com.vyra.feature.chat.ChatDetailsRoute
import com.vyra.feature.chat.ChatDetailsScreen
import com.vyra.feature.chat.ChatScreen
import com.vyra.feature.chat.ChatsScreen
import com.vyra.feature.chat.NewChatScreen
import com.vyra.feature.chat.SendPostRoute
import com.vyra.feature.chat.SendPostScreen
import com.vyra.feature.communities.BannedMembersRoute
import com.vyra.feature.communities.BannedMembersScreen
import com.vyra.feature.communities.CommunitiesRoute
import com.vyra.feature.communities.CommunitiesScreen
import com.vyra.feature.communities.CommunityLogRoute
import com.vyra.feature.communities.CommunityLogScreen
import com.vyra.feature.communities.CommunityMembersRoute
import com.vyra.feature.communities.CommunityMembersScreen
import com.vyra.feature.communities.CommunityPostRoute
import com.vyra.feature.communities.CommunityPostScreen
import com.vyra.feature.communities.CommunityRoute
import com.vyra.feature.communities.CommunityScreen
import com.vyra.feature.communities.EditCommunityRoute
import com.vyra.feature.communities.EditCommunityScreen
import com.vyra.feature.communities.JoinRequestsRoute
import com.vyra.feature.communities.JoinRequestsScreen
import com.vyra.feature.communities.ManageCommunityRoute
import com.vyra.feature.communities.ManageCommunityScreen
import com.vyra.feature.communities.NewCommunityRoute
import com.vyra.feature.communities.NewCommunityScreen
import com.vyra.feature.communities.RemovedPostsRoute
import com.vyra.feature.communities.RemovedPostsScreen
import com.vyra.feature.create.CreateScreen
import com.vyra.feature.create.EditPostRoute
import com.vyra.feature.create.EditPostScreen
import com.vyra.feature.create.CreateSheet
import com.vyra.feature.create.CreateRoute
import com.vyra.feature.create.DraftsRoute
import com.vyra.feature.create.DraftsScreen
import com.vyra.feature.create.NewReelRoute
import com.vyra.feature.create.NewStoryRoute
import com.vyra.feature.create.UploadsBar
import com.vyra.feature.create.NewReelScreen
import com.vyra.feature.create.NewStoryScreen
import com.vyra.feature.explore.HashtagRoute
import com.vyra.feature.explore.HashtagScreen
import com.vyra.feature.explore.SearchScreen
import com.vyra.feature.explore.SimilarRoute
import com.vyra.feature.explore.SimilarScreen
import com.vyra.feature.home.HomeScreen
import com.vyra.feature.live.GoLiveRoute
import com.vyra.feature.live.GoLiveScreen
import com.vyra.feature.live.LiveRoomScreen
import com.vyra.feature.live.LiveRoute
import com.vyra.feature.live.LiveViewersRoute
import com.vyra.feature.live.LiveViewersScreen
import com.vyra.feature.live.LivesRoute
import com.vyra.feature.live.LivesScreen
import com.vyra.feature.missions.EnrollmentRoute
import com.vyra.feature.missions.EnrollmentScreen
import com.vyra.feature.missions.MissionCard
import com.vyra.feature.missions.MissionRoute
import com.vyra.feature.missions.MissionScreen
import com.vyra.feature.missions.MissionsRoute
import com.vyra.feature.missions.MissionsScreen
import com.vyra.feature.notifications.NotificationPrompt
import com.vyra.feature.notifications.NotificationsScreen
import com.vyra.feature.notifications.openNotificationSettings
import com.vyra.feature.opportunities.EditOpportunityRoute
import com.vyra.feature.opportunities.InterestedRoute
import com.vyra.feature.opportunities.InterestedScreen
import com.vyra.feature.opportunities.NewOpportunityRoute
import com.vyra.feature.opportunities.NewOpportunityScreen
import com.vyra.feature.opportunities.OpportunitiesRoute
import com.vyra.feature.opportunities.OpportunitiesScreen
import com.vyra.feature.opportunities.OpportunityRoute
import com.vyra.feature.opportunities.OpportunityScreen
import com.vyra.feature.posts.CommentsSheet
import com.vyra.feature.posts.InsightsRoute
import com.vyra.feature.posts.InsightsScreen
import com.vyra.feature.posts.PostRoute
import com.vyra.feature.posts.PostScreen
import com.vyra.feature.profile.EditProfileScreen
import com.vyra.feature.profile.OwnProfileScreen
import com.vyra.feature.profile.ProfileStorySlots
import com.vyra.feature.profile.ChosenPeopleRoute
import com.vyra.feature.profile.ChosenPeopleScreen
import com.vyra.feature.profile.PeopleRoute
import com.vyra.feature.profile.PeopleScreen
import com.vyra.feature.profile.ActivityRoute
import com.vyra.feature.profile.ActivityScreen
import com.vyra.feature.profile.ArchiveRoute
import com.vyra.feature.profile.ArchiveScreen
import com.vyra.feature.profile.SavedRoute
import com.vyra.feature.profile.SavedScreen
import com.vyra.feature.profile.TagReviewRoute
import com.vyra.feature.profile.TagReviewScreen
import com.vyra.feature.profile.UserProfileScreen
import com.vyra.feature.profile.UserRoute
import com.vyra.feature.reels.ReelsScreen
import com.vyra.feature.reels.SoundRoute
import com.vyra.feature.reels.SoundScreen
import com.vyra.feature.safety.ReportRoute
import com.vyra.feature.safety.ReportScreen
import com.vyra.feature.settings.DataExportRoute
import com.vyra.feature.settings.DataExportScreen
import com.vyra.feature.settings.DeleteAccountRoute
import com.vyra.feature.settings.DeleteAccountScreen
import com.vyra.feature.settings.DevicesRoute
import com.vyra.feature.settings.DevicesScreen
import com.vyra.feature.settings.LegalRoute
import com.vyra.feature.settings.LegalScreen
import com.vyra.feature.settings.NewTermsDialog
import com.vyra.feature.settings.EmailRoute
import com.vyra.feature.settings.EmailScreen
import com.vyra.feature.settings.InterestsRoute
import com.vyra.feature.settings.InterestsScreen
import com.vyra.feature.settings.LanguageRoute
import com.vyra.feature.settings.LanguageScreen
import com.vyra.feature.settings.PasswordRoute
import com.vyra.feature.settings.PasswordScreen
import com.vyra.feature.settings.AccountStatusRoute
import com.vyra.feature.settings.AccountStatusScreen
import com.vyra.feature.settings.PrivacyRoute
import com.vyra.feature.settings.PrivacyScreen
import com.vyra.feature.settings.TimeReminders
import com.vyra.feature.settings.TimeSpentRoute
import com.vyra.feature.settings.TimeSpentScreen
import com.vyra.feature.settings.TwoFactorSettingsRoute
import com.vyra.feature.settings.TwoFactorSettingsScreen
import com.vyra.feature.settings.ProblemsRoute
import com.vyra.feature.settings.ProblemsScreen
import com.vyra.feature.settings.ReportProblemRoute
import com.vyra.feature.settings.ReportProblemScreen
import com.vyra.feature.settings.SecurityActivityRoute
import com.vyra.feature.settings.SecurityActivityScreen
import com.vyra.feature.settings.SettingsScreen
import com.vyra.feature.stories.HighlightEditorRoute
import com.vyra.feature.stories.HighlightEditorScreen
import com.vyra.feature.stories.ProfileHighlights
import com.vyra.feature.stories.ProfileStoryAvatar
import com.vyra.feature.stories.StoriesRoute
import com.vyra.feature.stories.StoriesScreen
import com.vyra.feature.stories.StoryTray
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.Serializable

@Serializable private data object HomeTab
@Serializable private data object ReelsTab
@Serializable private data object ChatTab
@Serializable private data object AuriTab
@Serializable private data object SearchTab
@Serializable private data object ProfileTab
@Serializable private data object SettingsRoute
@Serializable private data object EditProfileRoute
@Serializable private data object NewChatRoute
@Serializable private data object ChatRequestsRoute
@Serializable private data object NotificationsRoute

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
fun MainScreen(opened: OpenedNotification?, onOpened: () -> Unit, live: LiveViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    WatchClosedScreens(nav)
    val unread by live.unreadChats.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // New messages arrive on every screen, but only while the app is visible.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                live.setVisible(true)
                awaitCancellation()
            } finally {
                live.setVisible(false)
            }
        }
    }
    // Someone calling opens the call screen over whatever is showing.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            live.incomingCalls.collect { nav.navigate(CallRoute(callId = it.id, video = it.isVideo)) { launchSingleTop = true } }
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    // Screens with their own bar at the bottom, or a form to finish, use the whole height.
    val showTabs = entry?.destination?.let { screen ->
        !screen.hasRoute<PostRoute>() && !screen.hasRoute<CreateRoute>() && !screen.hasRoute<EditPostRoute>() &&
            !screen.hasRoute<NewStoryRoute>() && !screen.hasRoute<NewReelRoute>() && !screen.hasRoute<StoriesRoute>() &&
            !screen.hasRoute<HighlightEditorRoute>() &&
            !screen.hasRoute<EditProfileRoute>() && !screen.hasRoute<ReportRoute>() &&
            !screen.hasRoute<ChatRoute>() && !screen.hasRoute<NewChatRoute>() && !screen.hasRoute<SendPostRoute>() &&
            !screen.hasRoute<ChatDetailsRoute>() && !screen.hasRoute<AddPeopleRoute>() &&
            !screen.hasRoute<CommunityPostRoute>() && !screen.hasRoute<NewCommunityRoute>() &&
            !screen.hasRoute<EditCommunityRoute>() &&
            !screen.hasRoute<OpportunityRoute>() && !screen.hasRoute<NewOpportunityRoute>() &&
            !screen.hasRoute<EditOpportunityRoute>() &&
            !screen.hasRoute<PasswordRoute>() && !screen.hasRoute<DeleteAccountRoute>() &&
            !screen.hasRoute<DataExportRoute>() && !screen.hasRoute<TwoFactorSettingsRoute>() &&
            !screen.hasRoute<InterestsRoute>() && !screen.hasRoute<EmailRoute>() &&
            !screen.hasRoute<LiveRoute>() && !screen.hasRoute<GoLiveRoute>() && !screen.hasRoute<ReportProblemRoute>() &&
            !screen.hasRoute<CallRoute>()
    } ?: true
    val onReels = entry?.destination?.hasRoute<ReelsTab>() == true
    var creating by rememberSaveable { mutableStateOf(false) }
    // The post whose comments are open in a sheet over Home or Reels.
    var commentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    // New versions of the terms are accepted before anything else.
    NewTermsDialog()
    // Not in the middle of a call or a live: it's shown once that is over.
    val busy = entry?.destination?.let { it.hasRoute<CallRoute>() || it.hasRoute<LiveRoute>() } == true
    TimeReminders(busy, onSettings = { nav.navigate(TimeSpentRoute) { launchSingleTop = true } })
    val onDraft = { draft: Creation ->
        val route: Any = when (draft.kind) {
            CreationKind.POST -> CreateRoute(draft.id)
            CreationKind.REEL -> NewReelRoute(draftId = draft.id)
            CreationKind.STORY -> NewStoryRoute(draft.id)
        }
        nav.navigate(route) { launchSingleTop = true }
    }
    val bar = @Composable {
        Column {
            UploadsBar(onEdit = onDraft)
            TabBar(nav, entry, unread)
        }
    }
    Scaffold(
        bottomBar = {
            when {
                // Reels are dark in both themes, so the tabs under them are too.
                showTabs && onReels -> VyraTheme(dark = true, content = bar)
                showTabs -> bar()
            }
        },
    ) { padding ->
        val onUser = { username: String -> nav.openOnce(UserRoute(username)) }
        val onPostFrom = { id: String, source: ViewSource -> nav.navigate(PostRoute(id, source = source)) }
        val onPost = { id: String -> onPostFrom(id, ViewSource.OTHER) }
        val onProfilePost = { id: String -> onPostFrom(id, ViewSource.PROFILE) }
        val onPeople = { list: PeopleList, username: String -> nav.navigate(PeopleRoute(list, username)) }
        val onBack: () -> Unit = { nav.popBackStack() }
        val onReport = { target: ReportTarget, id: String, username: String ->
            nav.navigate(ReportRoute(target, id, username)) { launchSingleTop = true }
        }
        val onSendPost = { post: Post -> nav.navigate(SendPostRoute(post.id)) { launchSingleTop = true } }
        val onChat = { id: String -> nav.openOnce(ChatRoute(id = id)) }
        val onEditPost = { post: Post -> nav.navigate(EditPostRoute(post.id)) { launchSingleTop = true } }
        val onInsights = { post: Post -> nav.navigate(InsightsRoute(post.id)) { launchSingleTop = true } }
        val onReportPost = { post: Post -> onReport(ReportTarget.POST, post.id, post.author.username) }
        commentsFor?.let { postId ->
            val sheet = @Composable {
                CommentsSheet(
                    postId = postId,
                    onDismiss = { commentsFor = null },
                    onUser = onUser,
                    onReport = { onReport(ReportTarget.COMMENT, it.id, it.author.username) },
                )
            }
            // Over reels the sheet is dark too, like everything there; elsewhere it follows the app's theme.
            if (onReels) VyraTheme(dark = true, content = sheet) else sheet()
        }
        // Without the tabs, the screen itself keeps clear of the system bars.
        val insets = when {
            !showTabs -> Modifier
            // A reel also fills the space behind the clock.
            onReels -> PaddingValues(bottom = padding.calculateBottomPadding())
                .let { Modifier.padding(it).consumeWindowInsets(it) }
            else -> Modifier.padding(padding).consumeWindowInsets(padding)
        }
        val onNewStory = { nav.navigate(NewStoryRoute()) { launchSingleTop = true } }
        val onHighlightEditor = { route: HighlightEditorRoute -> nav.navigate(route) { launchSingleTop = true } }
        // A profile's story ring and highlights; only your own profile tab can add or change highlights.
        val storySlots = { isOwn: Boolean ->
            ProfileStorySlots(
                avatar = { user ->
                    ProfileStoryAvatar(user, 88.dp) { nav.navigate(StoriesRoute(it, alone = true)) { launchSingleTop = true } }
                },
                highlights = { user ->
                    ProfileHighlights(
                        username = user.username,
                        isOwn = isOwn,
                        onOpen = { nav.navigate(StoriesRoute(user.username, highlightId = it.id)) { launchSingleTop = true } },
                        onNew = { onHighlightEditor(HighlightEditorRoute()) },
                        onEdit = { onHighlightEditor(HighlightEditorRoute(id = it.id)) },
                    )
                },
            )
        }
        val onNewReel = { nav.navigate(NewReelRoute()) { launchSingleTop = true } }
        val context = LocalContext.current
        val onDestination = { destination: Destination ->
            when (destination) {
                is Destination.Chat -> onChat(destination.id)
                is Destination.Post -> nav.navigate(PostRoute(destination.id, destination.comments))
                is Destination.Person -> onUser(destination.username)
                Destination.FollowRequests -> onPeople(PeopleList.REQUESTS, "")
                Destination.TagReview -> nav.navigate(TagReviewRoute) { launchSingleTop = true }
                Destination.Notifications -> nav.navigate(NotificationsRoute) { launchSingleTop = true }
                is Destination.Mission -> nav.openOnce(EnrollmentRoute(destination.enrollmentId))
                Destination.Missions -> nav.navigate(MissionsRoute) { launchSingleTop = true }
                is Destination.Community -> nav.openOnce(CommunityRoute(destination.slug))
                is Destination.CommunityPost -> nav.openOnce(CommunityPostRoute(destination.id))
                is Destination.JoinRequests -> nav.openOnce(JoinRequestsRoute(destination.slug))
                is Destination.Opportunity -> nav.openOnce(OpportunityRoute(destination.id))
                Destination.AccountStatus -> nav.navigate(AccountStatusRoute) { launchSingleTop = true }
                Destination.DataExport -> nav.navigate(DataExportRoute) { launchSingleTop = true }
                is Destination.Live -> nav.openOnce(LiveRoute(destination.id))
                is Destination.Call ->
                    nav.navigate(CallRoute(callId = destination.id, answer = destination.answer)) { launchSingleTop = true }
            }
        }
        NavHost(nav, startDestination = HomeTab, modifier = insets) {
            composable<HomeTab> {
                HomeScreen(
                    onCreate = { creating = true },
                    onPost = { onPostFrom(it, ViewSource.FEED) },
                    onComments = { commentsFor = it },
                    onUser = onUser,
                    onFindPeople = { nav.openTab(Tab.SEARCH) },
                    onReport = onReportPost,
                    onSend = onSendPost,
                    onEdit = onEditPost,
                    onInsights = onInsights,
                    storyTray = {
                        StoryTray(
                            onOpen = { nav.navigate(StoriesRoute(it)) { launchSingleTop = true } },
                            onCreate = onNewStory,
                        )
                    },
                    bell = { Bell(live) { onDestination(Destination.Notifications) } },
                )
            }
            composable<ReelsTab> {
                ReelsScreen(
                    onCreate = onNewReel,
                    onComments = { commentsFor = it },
                    onUser = onUser,
                    onReport = onReportPost,
                    onSend = onSendPost,
                    onEdit = onEditPost,
                    onInsights = onInsights,
                    onSimilar = { nav.navigate(SimilarRoute(it)) { launchSingleTop = true } },
                    onSound = { nav.navigate(SoundRoute(it)) { launchSingleTop = true } },
                )
            }
            composable<SoundRoute> {
                SoundScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onPost = onPost,
                    onUseSound = { nav.navigate(NewReelRoute(soundId = it)) { launchSingleTop = true } },
                )
            }
            composable<SimilarRoute> { SimilarScreen(onBack, onPost = { onPostFrom(it, ViewSource.EXPLORE) }) }
            composable<HashtagRoute> { HashtagScreen(onBack, onPost = { onPostFrom(it, ViewSource.HASHTAG) }) }
            composable<ChatTab> {
                ChatsScreen(
                    onChat = onChat,
                    onNewChat = { nav.navigate(NewChatRoute) { launchSingleTop = true } },
                    onRequests = { nav.navigate(ChatRequestsRoute) { launchSingleTop = true } },
                    onCalls = { nav.navigate(CallHistoryRoute) { launchSingleTop = true } },
                    prompt = { NotificationPrompt() },
                )
            }
            composable<ChatRequestsRoute> { ChatRequestsScreen(onBack, onChat) }
            composable<ChatRoute> {
                ChatScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onPost = { onPostFrom(it, ViewSource.SHARED) },
                    onReport = { onReport(ReportTarget.MESSAGE, it.id.orEmpty(), it.sender?.username.orEmpty()) },
                    onDetails = { nav.navigate(ChatDetailsRoute(it)) { launchSingleTop = true } },
                    onCall = { chatId, video -> nav.navigate(CallRoute(chatId = chatId, video = video)) { launchSingleTop = true } },
                    onAuri = { nav.openTab(Tab.AURI) },
                )
            }
            composable<CallRoute> { CallScreen(onBack = onBack) }
            composable<CallHistoryRoute> {
                CallHistoryScreen(
                    onBack = onBack,
                    onChat = onChat,
                    onCall = { chatId, video -> nav.navigate(CallRoute(chatId = chatId, video = video)) { launchSingleTop = true } },
                )
            }
            composable<ChatDetailsRoute> {
                ChatDetailsScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onAddPeople = { nav.navigate(AddPeopleRoute(it)) { launchSingleTop = true } },
                    onCall = { chatId, video -> nav.navigate(CallRoute(chatId = chatId, video = video)) { launchSingleTop = true } },
                    onReportUser = { onReport(ReportTarget.USER, it, it) },
                    // The chat is gone too: back to the list.
                    onClosed = { nav.popBackStack<ChatRoute>(inclusive = true) },
                )
            }
            composable<AddPeopleRoute> { AddPeopleScreen(onBack) }
            composable<NewChatRoute> {
                NewChatScreen(
                    onBack = onBack,
                    // Going back from the new chat leads to the list, not to choosing people again.
                    onChat = { nav.navigate(ChatRoute(id = it)) { popUpTo<NewChatRoute> { inclusive = true } } },
                )
            }
            composable<SendPostRoute> { SendPostScreen(onBack) }
            composable<AuriTab> {
                AuriScreen(
                    onOpen = onDestination,
                    onMissions = { onDestination(Destination.Missions) },
                    missionCard = {
                        MissionCard(onOpen = { id -> onDestination(id?.let(Destination::Mission) ?: Destination.Missions) })
                    },
                )
            }
            composable<MissionsRoute> {
                MissionsScreen(
                    onBack = onBack,
                    onMission = { nav.navigate(MissionRoute(it)) { launchSingleTop = true } },
                    onEnrollment = { onDestination(Destination.Mission(it)) },
                )
            }
            composable<MissionRoute> {
                MissionScreen(
                    onBack = onBack,
                    // Back from the started mission leads to where the mission was found, not to starting it again.
                    onStarted = { nav.navigate(EnrollmentRoute(it)) { popUpTo<MissionRoute> { inclusive = true } } },
                )
            }
            composable<EnrollmentRoute> {
                EnrollmentScreen(onBack = onBack, onMission = { nav.navigate(MissionRoute(it)) { launchSingleTop = true } })
            }
            composable<SearchTab> {
                SearchScreen(
                    onUser = onUser,
                    onPost = onPostFrom,
                    onTag = { nav.navigate(HashtagRoute(it)) { launchSingleTop = true } },
                    onCommunities = { nav.navigate(CommunitiesRoute) { launchSingleTop = true } },
                    onOpportunities = { nav.navigate(OpportunitiesRoute) { launchSingleTop = true } },
                    onLives = { nav.navigate(LivesRoute()) { launchSingleTop = true } },
                )
            }
            composable<LivesRoute> {
                LivesScreen(
                    onBack = onBack,
                    onLive = { onDestination(Destination.Live(it)) },
                    onGoLive = { nav.navigate(GoLiveRoute(it?.slug, it?.name)) { launchSingleTop = true } },
                )
            }
            composable<GoLiveRoute> {
                GoLiveScreen(
                    onBack = onBack,
                    // Back from the live leads to the list, not to the form again.
                    onCreated = { nav.navigate(LiveRoute(it)) { popUpTo<GoLiveRoute> { inclusive = true } } },
                )
            }
            composable<LiveRoute> {
                LiveRoomScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onViewers = { nav.navigate(LiveViewersRoute(it)) { launchSingleTop = true } },
                    onReportLive = { onReport(ReportTarget.LIVE, it.id, it.host.username) },
                    onReportComment = { onReport(ReportTarget.LIVE_COMMENT, it.id, it.author.username) },
                )
            }
            composable<LiveViewersRoute> { LiveViewersScreen(onBack, onUser) }
            composable<OpportunitiesRoute> {
                OpportunitiesScreen(
                    onBack = onBack,
                    onOpportunity = { onDestination(Destination.Opportunity(it)) },
                    onNew = { nav.navigate(NewOpportunityRoute) { launchSingleTop = true } },
                )
            }
            composable<NewOpportunityRoute> {
                NewOpportunityScreen(
                    onClose = onBack,
                    // Back from the new listing leads to the list, not to the form again.
                    onSaved = { nav.navigate(OpportunityRoute(it)) { popUpTo<NewOpportunityRoute> { inclusive = true } } },
                )
            }
            composable<EditOpportunityRoute> { NewOpportunityScreen(onClose = onBack, onSaved = { onBack() }) }
            composable<OpportunityRoute> {
                OpportunityScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onCommunity = { onDestination(Destination.Community(it)) },
                    onInterested = { nav.navigate(InterestedRoute(it)) { launchSingleTop = true } },
                    onEdit = { nav.navigate(EditOpportunityRoute(it)) { launchSingleTop = true } },
                    onReport = { onReport(ReportTarget.OPPORTUNITY, it.id, it.organizer.username) },
                )
            }
            composable<InterestedRoute> { InterestedScreen(onBack, onUser) }
            composable<CommunitiesRoute> {
                CommunitiesScreen(
                    onBack = onBack,
                    onCommunity = { onDestination(Destination.Community(it)) },
                    onNew = { nav.navigate(NewCommunityRoute) { launchSingleTop = true } },
                )
            }
            composable<NewCommunityRoute> {
                NewCommunityScreen(
                    onClose = onBack,
                    // Back from the new community leads to the list, not to the form again.
                    onCreated = { nav.navigate(CommunityRoute(it)) { popUpTo<NewCommunityRoute> { inclusive = true } } },
                )
            }
            composable<CommunityRoute> {
                CommunityScreen(
                    onBack = onBack,
                    onPost = { onDestination(Destination.CommunityPost(it)) },
                    onUser = onUser,
                    onRequests = { onDestination(Destination.JoinRequests(it)) },
                    onMembers = { nav.navigate(CommunityMembersRoute(it)) { launchSingleTop = true } },
                    onManage = { nav.navigate(ManageCommunityRoute(it)) { launchSingleTop = true } },
                    onLives = { nav.navigate(LivesRoute(it.slug, it.name)) { launchSingleTop = true } },
                    onReportPost = { onReport(ReportTarget.COMMUNITY_POST, it.id, it.author.username) },
                    onReportCommunity = { onReport(ReportTarget.COMMUNITY, it.id, "") },
                )
            }
            composable<CommunityPostRoute> {
                CommunityPostScreen(
                    onBack = onBack,
                    onCommunity = { onDestination(Destination.Community(it)) },
                    onUser = onUser,
                    onReportPost = { onReport(ReportTarget.COMMUNITY_POST, it.id, it.author.username) },
                    onReportComment = { onReport(ReportTarget.COMMUNITY_COMMENT, it.id, it.author.username) },
                )
            }
            composable<JoinRequestsRoute> { JoinRequestsScreen(onBack, onUser) }
            composable<ManageCommunityRoute> {
                ManageCommunityScreen(
                    onBack = onBack,
                    onEdit = { nav.navigate(EditCommunityRoute(it)) { launchSingleTop = true } },
                    onMembers = { nav.navigate(CommunityMembersRoute(it)) { launchSingleTop = true } },
                    onRequests = { onDestination(Destination.JoinRequests(it)) },
                    onBanned = { nav.navigate(BannedMembersRoute(it)) { launchSingleTop = true } },
                    onRemovedPosts = { nav.navigate(RemovedPostsRoute(it)) { launchSingleTop = true } },
                    onLog = { nav.navigate(CommunityLogRoute(it)) { launchSingleTop = true } },
                    onHandOver = { nav.navigate(CommunityMembersRoute(it, handOver = true)) { launchSingleTop = true } },
                    // Its own page is gone too.
                    onDeleted = { nav.popBackStack<CommunityRoute>(inclusive = true) },
                )
            }
            composable<EditCommunityRoute> { EditCommunityScreen(onBack) }
            composable<CommunityMembersRoute> { CommunityMembersScreen(onBack, onUser) }
            composable<BannedMembersRoute> { BannedMembersScreen(onBack, onUser) }
            composable<RemovedPostsRoute> { RemovedPostsScreen(onBack, onUser) }
            composable<CommunityLogRoute> { CommunityLogScreen(onBack, onUser) }
            composable<ProfileTab> {
                OwnProfileScreen(
                    onSettings = { nav.navigate(SettingsRoute) },
                    onEdit = { nav.navigate(EditProfileRoute) { launchSingleTop = true } },
                    onPost = onProfilePost,
                    onPeople = onPeople,
                    stories = storySlots(true),
                )
            }
            composable<NotificationsRoute> { NotificationsScreen(onBack, onDestination) }
            composable<SettingsRoute> {
                SettingsScreen(
                    onBack = onBack,
                    onNotifications = context::openNotificationSettings,
                    onCloseFriends = { nav.navigate(ChosenPeopleRoute(PeopleList.CLOSE_FRIENDS)) { launchSingleTop = true } },
                    onStoryHidden = { nav.navigate(ChosenPeopleRoute(PeopleList.STORY_HIDDEN)) { launchSingleTop = true } },
                    onBlocked = { onPeople(PeopleList.BLOCKED, "") },
                    onRestricted = { onPeople(PeopleList.RESTRICTED, "") },
                    onMuted = { onPeople(PeopleList.MUTED, "") },
                    onAccountStatus = { nav.navigate(AccountStatusRoute) { launchSingleTop = true } },
                    onDevices = { nav.navigate(DevicesRoute) { launchSingleTop = true } },
                    onSecurityActivity = { nav.navigate(SecurityActivityRoute) { launchSingleTop = true } },
                    onPassword = { nav.navigate(PasswordRoute) { launchSingleTop = true } },
                    onInterests = { nav.navigate(InterestsRoute) { launchSingleTop = true } },
                    onActivity = { nav.navigate(ActivityRoute) { launchSingleTop = true } },
                    onTimeSpent = { nav.navigate(TimeSpentRoute) { launchSingleTop = true } },
                    onSaved = { nav.navigate(SavedRoute) { launchSingleTop = true } },
                    onArchive = { nav.navigate(ArchiveRoute) { launchSingleTop = true } },
                    onLanguage = { nav.navigate(LanguageRoute) { launchSingleTop = true } },
                    onPrivacy = { nav.navigate(PrivacyRoute) { launchSingleTop = true } },
                    onEmail = { nav.navigate(EmailRoute) { launchSingleTop = true } },
                    onTwoFactor = { nav.navigate(TwoFactorSettingsRoute) { launchSingleTop = true } },
                    onDeleteAccount = { nav.navigate(DeleteAccountRoute) { launchSingleTop = true } },
                    onDownloadData = { nav.navigate(DataExportRoute) { launchSingleTop = true } },
                    onLegal = { nav.navigate(LegalRoute) { launchSingleTop = true } },
                    onReportProblem = { nav.navigate(ReportProblemRoute) { launchSingleTop = true } },
                )
            }
            composable<DevicesRoute> { DevicesScreen(onBack) }
            composable<SecurityActivityRoute> {
                SecurityActivityScreen(
                    onBack,
                    onPassword = { nav.navigate(PasswordRoute) { launchSingleTop = true } },
                    onDevices = { nav.navigate(DevicesRoute) { launchSingleTop = true } },
                )
            }
            composable<PasswordRoute> { PasswordScreen(onBack) }
            composable<AccountStatusRoute> { AccountStatusScreen(onBack) }
            composable<PrivacyRoute> { PrivacyScreen(onBack, onReviewTags = { onDestination(Destination.TagReview) }) }
            composable<InterestsRoute> { InterestsScreen(onBack) }
            composable<TimeSpentRoute> { TimeSpentScreen(onBack) }
            composable<LanguageRoute> { LanguageScreen(onBack) }
            composable<EmailRoute> {
                EmailScreen(
                    onBack = onBack,
                    onSetPassword = { nav.navigate(PasswordRoute) { popUpTo<EmailRoute> { inclusive = true } } },
                )
            }
            composable<TwoFactorSettingsRoute> {
                TwoFactorSettingsScreen(
                    onBack = onBack,
                    onSetPassword = { nav.navigate(PasswordRoute) { popUpTo<TwoFactorSettingsRoute> { inclusive = true } } },
                )
            }
            composable<DeleteAccountRoute> {
                DeleteAccountScreen(
                    onBack = onBack,
                    onSetPassword = { nav.navigate(PasswordRoute) { popUpTo<DeleteAccountRoute> { inclusive = true } } },
                    onDownloadData = { nav.navigate(DataExportRoute) { launchSingleTop = true } },
                )
            }
            composable<DataExportRoute> {
                DataExportScreen(
                    onBack = onBack,
                    onSetPassword = { nav.navigate(PasswordRoute) { popUpTo<DataExportRoute> { inclusive = true } } },
                )
            }
            composable<LegalRoute> { LegalScreen(onBack) }
            composable<ReportProblemRoute> {
                ReportProblemScreen(onBack = onBack, onReports = { nav.navigate(ProblemsRoute) { launchSingleTop = true } })
            }
            composable<ProblemsRoute> { ProblemsScreen(onBack) }
            composable<CreateRoute> { CreateScreen(onClose = onBack) }
            composable<DraftsRoute> { DraftsScreen(onBack, onOpen = onDraft) }
            composable<EditPostRoute> { EditPostScreen(onClose = onBack) }
            composable<NewStoryRoute> { NewStoryScreen(onClose = onBack) }
            composable<NewReelRoute> { NewReelScreen(onClose = onBack) }
            composable<StoriesRoute> {
                StoriesScreen(
                    onClose = onBack,
                    onUser = onUser,
                    onReport = { onReport(ReportTarget.STORY, it.id, it.author.username) },
                    onNewHighlight = { onHighlightEditor(HighlightEditorRoute(storyId = it)) },
                )
            }
            composable<HighlightEditorRoute> { HighlightEditorScreen(onClose = onBack) }
            composable<EditProfileRoute> { EditProfileScreen(onClose = onBack) }
            composable<PostRoute> {
                PostScreen(
                    onBack = onBack,
                    onUser = onUser,
                    onPost = onPost,
                    onReportPost = onReportPost,
                    onSendPost = onSendPost,
                    onEditPost = onEditPost,
                    onInsights = onInsights,
                    onReportComment = { onReport(ReportTarget.COMMENT, it.id, it.author.username) },
                )
            }
            composable<InsightsRoute> { InsightsScreen(onBack) }
            composable<UserRoute> {
                UserProfileScreen(
                    onBack = onBack,
                    onPost = onProfilePost,
                    onPeople = onPeople,
                    onReport = { onReport(ReportTarget.USER, it, it) },
                    onMessage = { nav.navigate(ChatRoute(username = it)) { launchSingleTop = true } },
                    stories = storySlots(false),
                )
            }
            composable<ReportRoute> { ReportScreen(onBack) }
            composable<ChosenPeopleRoute> { ChosenPeopleScreen(onBack = onBack, onUser = onUser) }
            composable<PeopleRoute> { PeopleScreen(onBack, onUser) }
            composable<ActivityRoute> { ActivityScreen(onBack, onPost, onComment = { nav.navigate(PostRoute(it, comments = true)) }) }
            composable<ArchiveRoute> { ArchiveScreen(onBack, onPost) }
            composable<SavedRoute> { SavedScreen(onBack, onPost) }
            composable<TagReviewRoute> { TagReviewScreen(onBack, onUser, onPost) }
        }
        // After the NavHost, which has to know its screens before one can open.
        LaunchedEffect(opened) {
            if (opened != null) {
                onDestination(opened.destination)
                opened.id?.let(live::markRead)
                onOpened()
            }
        }
        if (creating) {
            val choose = { open: () -> Unit ->
                {
                    creating = false
                    open()
                }
            }
            CreateSheet(
                onPost = choose { nav.navigate(CreateRoute()) { launchSingleTop = true } },
                onStory = choose(onNewStory),
                onReel = choose(onNewReel),
                onDrafts = choose { nav.navigate(DraftsRoute) { launchSingleTop = true } },
                onDismiss = { creating = false },
            )
        }
    }
}

@Composable
private fun TabBar(nav: NavController, entry: NavBackStackEntry?, unread: Int) {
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
                icon = {
                    BadgedBox(badge = { if (tab == Tab.CHAT && unread > 0) UnreadBadge(unread, R.plurals.unread_chats) }) {
                        Icon(if (selected) tab.selectedIcon else tab.icon, contentDescription = null)
                    }
                },
                label = {
                    Text(
                        stringResource(tab.label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        // With large text, a long label shrinks to fit rather than being cut off.
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.labelSmall.fontSize),
                    )
                },
            )
        }
    }
}

@Composable
/** Home's way to notifications: a heart, as on Instagram, with the unread count. */
private fun Bell(live: LiveViewModel, onClick: () -> Unit) {
    val unread by live.unreadNotifications.collectAsStateWithLifecycle()
    IconButton(onClick) {
        BadgedBox(badge = { if (unread > 0) UnreadBadge(unread, R.plurals.unread_notifications) }) {
            Icon(Icons.Outlined.FavoriteBorder, stringResource(R.string.notifications))
        }
    }
}

@Composable
private fun UnreadBadge(count: Int, @PluralsRes label: Int) {
    val description = pluralStringResource(label, count, count)
    Badge(
        containerColor = VyraColors.Violet,
        contentColor = Color.White,
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(if (count > 9) "9+" else "$count") }
}

/**
 * Opens [route] unless it's already showing. `launchSingleTop` isn't enough for a screen about one thing: with
 * another chat or live on screen (tapping a notification), it keeps that screen and what it loaded.
 */
private inline fun <reified T : Any> NavController.openOnce(route: T) {
    val top = currentBackStackEntry
    if (top?.destination?.hasRoute<T>() == true && top.toRoute<T>() == route) return
    navigate(route)
}

private fun NavController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
