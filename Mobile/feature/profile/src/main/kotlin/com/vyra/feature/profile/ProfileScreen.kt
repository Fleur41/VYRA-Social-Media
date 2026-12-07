package com.vyra.feature.profile

import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.designsystem.Avatar
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VerifiedBadge
import com.vyra.core.designsystem.text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileState(val account: Account? = null, val refreshing: Boolean = false, val error: AppError? = null)

@HiltViewModel
class ProfileViewModel @Inject constructor(private val accounts: AccountRepository) : ViewModel() {
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<AppError?>(null)

    val state = combine(accounts.account, refreshing, error, ::ProfileState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileState())

    init {
        refresh()
    }

    fun refresh() {
        if (!refreshing.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            error.value = (accounts.refresh() as? Outcome.Failure)?.error
            refreshing.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(onSettings: () -> Unit, viewModel: ProfileViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.account?.let { "@${it.username}" }.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Outlined.Settings, stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(state.refreshing, viewModel::refresh, Modifier.fillMaxSize().padding(padding)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            ) {
                // Offline, the cached profile stays on screen under the message.
                state.error?.let { ErrorMessage(it.text()) }
                state.account?.let { ProfileHeader(it) }
            }
        }
    }
}

@Composable
private fun ProfileHeader(account: Account) {
    val uris = LocalUriHandler.current
    val name = account.displayName.ifBlank { account.username }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Avatar(account.avatarUrl, name, 88.dp)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Count(account.postsCount, stringResource(R.string.posts), Modifier.weight(1f))
            Count(account.followersCount, stringResource(R.string.followers), Modifier.weight(1f))
            Count(account.followingCount, stringResource(R.string.following), Modifier.weight(1f))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge)
            if (account.isVerified) VerifiedBadge()
            if (account.isPrivate) {
                Icon(Icons.Outlined.Lock, stringResource(R.string.private_account), Modifier.size(18.dp))
            }
        }
        if (account.bio.isNotBlank()) Text(account.bio)
        if (account.location.isNotBlank()) {
            Text(account.location, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (account.website.isNotBlank()) {
        TextButton(onClick = { runCatching { uris.openUri(account.website) } }) {
            Text(account.website.substringAfter("://").trimEnd('/'), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Count(value: Int, label: String, modifier: Modifier) {
    val locale = LocalLocale.current.platformLocale
    val text = CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT).format(value)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.semantics(mergeDescendants = true) { },
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
