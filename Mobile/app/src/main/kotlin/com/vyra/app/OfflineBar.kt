package com.vyra.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Counts each return to online. Saved, so it agrees with what screens saved after a rotation. */
@Composable
internal fun rememberReconnects(online: Boolean): Int {
    var reconnects by rememberSaveable { mutableIntStateOf(0) }
    var wasOnline by rememberSaveable { mutableStateOf(online) }
    LaunchedEffect(online) {
        if (online && !wasOnline) reconnects++
        wasOnline = online
    }
    return reconnects
}

/**
 * Says so at the top while the phone is offline. The bar takes the status bar's space, so the
 * screen below it doesn't leave room for the status bar a second time.
 */
@Composable
internal fun WithOfflineBar(online: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = !online) {
            Text(
                stringResource(R.string.offline),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val below = if (online) Modifier else Modifier.consumeWindowInsets(WindowInsets.statusBars)
        Box(Modifier.weight(1f).then(below)) { content() }
    }
}
