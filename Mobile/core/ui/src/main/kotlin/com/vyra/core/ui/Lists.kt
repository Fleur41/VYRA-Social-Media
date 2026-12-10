package com.vyra.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.vyra.core.common.AppError
import com.vyra.core.common.AppException
import com.vyra.core.data.User
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.RetryWhenBackOnline
import com.vyra.core.designsystem.text
import com.vyra.core.designsystem.R as DesignR

val LoadState.appError: AppError?
    get() = (this as? LoadState.Error)?.let { (it.error as? AppException)?.error ?: AppError.Unexpected }

/** Loading, failing and an empty list, for any paged list inside a LazyColumn. */
fun LazyListScope.pagingStatus(items: LazyPagingItems<*>, empty: @Composable () -> Unit) {
    val refresh = items.loadState.refresh
    when {
        refresh is LoadState.Error -> item(key = "error") { RetryRow(refresh.appError!!, items::retry) }
        refresh is LoadState.Loading && items.itemCount == 0 -> item(key = "loading") { LoadingRow() }
        items.itemCount == 0 && items.loadState.append.endOfPaginationReached -> item(key = "empty") { empty() }
    }
}

/** The end of the list while the next page loads or fails. */
fun LazyListScope.pagingFooter(items: LazyPagingItems<*>) {
    val append = items.loadState.append
    if (items.itemCount == 0) return
    when (append) {
        is LoadState.Loading -> item(key = "more") { LoadingRow() }
        is LoadState.Error -> item(key = "more-error") { RetryRow(append.appError!!, items::retry) }
        is LoadState.NotLoading -> Unit
    }
}

@Composable
fun LoadingRow(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun RetryRow(error: AppError, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth().padding(16.dp),
    ) {
        ErrorMessage(error.text())
        RetryWhenBackOnline(onRetry)
        TextButton(onClick = onRetry) { Text(stringResource(DesignR.string.retry)) }
    }
}

@Composable
fun PersonRow(user: User, onClick: (() -> Unit)?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Avatar(user.avatarUrl, user.name, 48.dp)
        Column(Modifier.weight(1f)) {
            PersonName(user)
            Text(
                "@${user.username}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
            )
        }
        trailing()
    }
}
