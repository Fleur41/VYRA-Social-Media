package com.vyra.feature.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vyra.core.data.AppNotification
import com.vyra.core.data.Destination
import com.vyra.core.data.NotificationRepository
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.designsystem.ScreenMessage
import com.vyra.core.designsystem.VyraColors
import com.vyra.core.ui.pagingFooter
import com.vyra.core.ui.pagingStatus
import com.vyra.core.ui.text
import com.vyra.core.ui.timeAgo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NotificationsViewModel @Inject constructor(private val repository: NotificationRepository) : ViewModel() {
    val notifications = repository.notifications().cachedIn(viewModelScope)

    /**
     * What's on screen stays marked as new until the list loads again. Not only the top one counts:
     * opening a push marks just that notification read, and older ones may still be new.
     */
    fun onSeen(anyUnreadShown: Boolean) {
        if (anyUnreadShown || repository.unread.value > 0) viewModelScope.launch { repository.markAllRead() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    onBack: () -> Unit,
    onOpen: (Destination) -> Unit,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val items = viewModel.notifications.collectAsLazyPagingItems()
    val refresh = items.loadState.refresh
    // Only once they are really here: a list that failed to load wasn't seen.
    LaunchedEffect(refresh) {
        if (refresh is LoadState.NotLoading && items.itemCount > 0) {
            viewModel.onSeen(anyUnreadShown = items.itemSnapshotList.any { it?.isRead == false })
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.notifications)) }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refresh is LoadState.Loading && items.itemCount > 0,
            onRefresh = items::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "prompt") { NotificationPrompt() }
                pagingStatus(items) {
                    ScreenMessage(
                        stringResource(R.string.no_notifications_title),
                        stringResource(R.string.no_notifications_body),
                    )
                }
                items(items.itemCount, key = items.itemKey { it.id }) { index ->
                    items[index]?.let { NotificationRow(it, onOpen) }
                }
                pagingFooter(items)
            }
        }
    }
}

@Composable
private fun NotificationRow(notification: AppNotification, onOpen: (Destination) -> Unit) {
    val actor = notification.actor
    val destination = notification.destination
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (destination != null) Modifier.clickable { onOpen(destination) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Avatar(actor?.avatarUrl, actor?.name ?: stringResource(DesignR.string.app_brand), 48.dp)
        Column(Modifier.weight(1f)) {
            val resources = LocalResources.current
            Text(
                notification.kind?.text(
                    resources, actor?.username.orEmpty(), notification.community, notification.mission,
                ) ?: listOfNotNull(actor?.let { "@${it.username}" }, notification.fallback).joinToString(" "),
                fontWeight = if (notification.isRead) null else FontWeight.SemiBold,
            )
            Text(
                timeAgo(notification.createdAt),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!notification.isRead) {
            val label = stringResource(R.string.new_notification)
            Box(Modifier.size(10.dp).background(VyraColors.Violet, CircleShape).semantics { contentDescription = label })
        }
    }
}
