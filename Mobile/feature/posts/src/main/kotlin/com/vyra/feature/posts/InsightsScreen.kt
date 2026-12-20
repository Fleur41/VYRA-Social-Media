package com.vyra.feature.posts

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vyra.core.data.Post
import com.vyra.core.data.PostInsights
import com.vyra.core.data.ViewSource
import com.vyra.core.designsystem.BackButton
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.ui.LoadingRow
import com.vyra.core.ui.RetryRow
import com.vyra.core.ui.compactNumber
import com.vyra.core.ui.timeAgo
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(onBack: () -> Unit, viewModel: InsightsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val post by viewModel.post.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.load()
        onStopOrDispose {}
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.insights_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            post?.let { About(it) }
            val insights = state.insights
            val error = state.error
            when {
                insights != null -> Numbers(insights)
                error != null -> RetryRow(error, viewModel::load)
                else -> LoadingRow()
            }
        }
    }
}

/** Which post it is: its picture, if it has one, and how its caption starts. */
@Composable
private fun About(post: Post) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        post.media.firstOrNull()?.imageUrl?.let { RemoteImage(it, null, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))) }
        Column(Modifier.weight(1f)) {
            if (post.caption.isNotBlank()) Text(post.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Quiet(timeAgo(post.createdAt))
        }
    }
}

@Composable
private fun Numbers(insights: PostInsights) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Quiet(stringResource(R.string.insights_views))
            Text(compactNumber(insights.views), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        }
        Quiet(stringResource(R.string.insights_note))
    }
    NumberRow(R.string.insights_likes, insights.likes)
    NumberRow(R.string.insights_comments, insights.comments)
    NumberRow(R.string.insights_reposts, insights.reposts)
    NumberRow(R.string.insights_saves, insights.saves)
    NumberRow(R.string.insights_shares, insights.shares)

    val days = pluralStringResource(R.plurals.insights_days, insights.recentDays, insights.recentDays)
    val all = insights.recentViews
    Title(R.string.insights_where, days)
    if (all == 0) Quiet(stringResource(R.string.insights_none), Modifier.padding(horizontal = 16.dp))
    insights.sources.forEach { (source, count) -> Share(source.label, count, all) }
    if (all > 0) {
        Title(R.string.insights_who, days)
        Share(R.string.insights_followers, insights.fromFollowers, all)
        Share(R.string.insights_others, all - insights.fromFollowers, all)
    }
    if (insights.shares > 0) {
        Title(R.string.insights_shared_how)
        NumberRow(R.string.insights_chat, insights.sentInChat)
        NumberRow(R.string.insights_outside, insights.sharedOutside)
        NumberRow(R.string.insights_link, insights.linksCopied)
    }
}

@Composable
private fun Title(@StringRes title: Int, note: String? = null) {
    Column(Modifier.padding(top = 16.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        )
        if (note != null) Quiet(note, Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp))
    }
}

@Composable
private fun NumberRow(@StringRes label: Int, value: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(stringResource(label), Modifier.weight(1f))
        Text(compactNumber(value), fontWeight = FontWeight.SemiBold)
    }
}

/** A part of [all] as a bar, with the numbers written out. */
@Composable
private fun Share(@StringRes label: Int, count: Int, all: Int) {
    val part = count.toFloat() / all
    val percent = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).format(part)
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(label), Modifier.weight(1f).alignByBaseline())
            Quiet(percent, Modifier.alignByBaseline())
            Text(compactNumber(count), fontWeight = FontWeight.SemiBold, modifier = Modifier.alignByBaseline())
        }
        Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)) {
            Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(MaterialTheme.colorScheme.primary, CircleShape))
        }
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = modifier)

private val ViewSource.label
    get() = when (this) {
        ViewSource.FEED -> R.string.insights_feed
        ViewSource.REELS -> R.string.insights_reels
        ViewSource.EXPLORE -> R.string.insights_explore
        ViewSource.PROFILE -> R.string.insights_profile
        ViewSource.SEARCH -> R.string.insights_search
        ViewSource.HASHTAG -> R.string.insights_hashtag
        ViewSource.SHARED -> R.string.insights_shared
        ViewSource.OTHER -> R.string.insights_other
    }
