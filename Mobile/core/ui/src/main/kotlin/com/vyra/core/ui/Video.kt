@file:OptIn(UnstableApi::class)

package com.vyra.core.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.MediaCache
import com.vyra.core.data.VideoProblem
import com.vyra.core.designsystem.RemoteImage
import com.vyra.core.designsystem.R as DesignR
import kotlinx.coroutines.delay

/** A video on screen. Make one with [rememberVideo] and show it with [VideoFrame]. */
@Stable
class VideoState internal constructor() {
    internal var player: ExoPlayer? by mutableStateOf(null)
    internal var attempt by mutableIntStateOf(0)
    internal var position = 0L

    /** Really moving: not paused and not waiting for the network. */
    var isPlaying by mutableStateOf(false)
        internal set
    var isLoading by mutableStateOf(true)
        internal set
    var hasFailed by mutableStateOf(false)
        internal set

    /** From 0 to 1. */
    val progress: Float
        get() = player?.let { if (it.duration > 0) it.currentPosition.toFloat() / it.duration else 0f } ?: 0f

    fun restart() {
        player?.seekTo(0)
    }

    fun retry() {
        hasFailed = false
        attempt++
    }
}

/**
 * Plays [url] while [playing], and gets it ready before that. The player exists only while the
 * screen is visible, because phones can decode only a few videos at once.
 * [onInterrupted] is for when something else needs the sound, such as a call or unplugged headphones.
 */
@Composable
fun rememberVideo(
    url: String,
    playing: Boolean,
    loop: Boolean = false,
    muted: Boolean = false,
    onInterrupted: () -> Unit = {},
    onEnded: () -> Unit = {},
): VideoState {
    val context = LocalContext.current
    // A signed link changes with every refresh; it's still the same video.
    val key = url.substringBefore('?')
    val state = remember(key) { VideoState() }
    val currentUrl by rememberUpdatedState(url)
    val currentPlaying by rememberUpdatedState(playing)
    val currentOnInterrupted by rememberUpdatedState(onInterrupted)
    val currentOnEnded by rememberUpdatedState(onEnded)

    LifecycleStartEffect(state, state.attempt) {
        val player = newPlayer(context, currentUrl)
        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        player.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    state.isPlaying = isPlaying
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    state.isLoading = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_ENDED) currentOnEnded()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    val byPerson = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
                    // The next video taking over the sound isn't an interruption: this one was already leaving.
                    if (!playWhenReady && !byPerson && currentPlaying) currentOnInterrupted()
                }

                override fun onPlayerError(error: PlaybackException) {
                    state.hasFailed = true
                    state.isLoading = false
                }
            },
        )
        player.seekTo(state.position)
        player.prepare()
        state.player = player
        onStopOrDispose {
            state.position = if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition
            state.player = null
            state.isPlaying = false
            player.release()
        }
    }
    val player = state.player
    LaunchedEffect(player, muted) {
        player?.volume = if (muted) 0f else 1f
        // Without sound there's no reason to stop someone's music.
        player?.setAudioAttributes(SOUND, !muted)
    }
    LaunchedEffect(player, playing) {
        if (playing && player?.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player?.playWhenReady = playing
    }
    return state
}

private val SOUND = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
    .build()

private fun newPlayer(context: Context, url: String): ExoPlayer {
    // Videos that aren't shared yet are already on the phone.
    val isRemote = url.startsWith("http")
    val source = if (isRemote) MediaCache.of(context).videoSource(url) else DefaultDataSource.Factory(context)
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(source))
        // Loads at most 15 seconds ahead: most people move on before the end, and data costs money.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 15_000, 500, 1_000).build())
        .setHandleAudioBecomingNoisy(true)
        .build()
        .apply { setMediaItem(MediaItem.fromUri(url)) }
}

/** Shows a video, with [poster] until its first picture is there. */
@Composable
fun VideoFrame(
    video: VideoState,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    poster: @Composable () -> Unit = {},
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.clipToBounds().then(if (video.isPlaying) Modifier.keepScreenOn() else Modifier),
    ) {
        ContentFrame(
            player = video.player,
            modifier = Modifier.fillMaxSize(),
            // Unlike a SurfaceView, it moves and clips together with the list around it.
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            contentScale = contentScale,
            keepContentOnReset = true,
            shutter = poster,
        )
    }
}

/** A still with a play button. Tapping plays, and tapping again pauses. */
@Composable
fun TapToPlayVideo(
    url: String,
    posterUrl: String?,
    description: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    playAtOnce: Boolean = false,
    /** After it has played for a second. */
    onPlayed: () -> Unit = {},
) {
    // Not saved: a video that was scrolled away doesn't start talking when it comes back.
    // Without a still, the player itself shows the first picture.
    var started by remember(url.substringBefore('?')) { mutableStateOf(posterUrl == null) }
    var playing by remember(url.substringBefore('?')) { mutableStateOf(playAtOnce) }
    val label = stringResource(if (playing) R.string.pause_video else R.string.play_video)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(Color.Black)
            .clickable(onClickLabel = label, role = Role.Button) {
                started = true
                playing = !playing
            }
            .semantics { if (description != null) contentDescription = description },
    ) {
        val poster = @Composable { RemoteImage(posterUrl, null, Modifier.fillMaxSize(), contentScale) }
        if (!started) {
            poster()
        } else {
            val stop = { playing = false }
            val video = rememberVideo(url, playing, onInterrupted = stop, onEnded = stop)
            val played by rememberUpdatedState(onPlayed)
            LaunchedEffect(video.isPlaying) {
                if (video.isPlaying) {
                    delay(1_000)
                    played()
                }
            }
            VideoFrame(video, Modifier.fillMaxSize(), contentScale, poster)
            when {
                video.hasFailed -> VideoFailed(video::retry)
                playing && video.isLoading -> CircularProgressIndicator(color = Color.White)
            }
            if (video.hasFailed) return@Box
        }
        if (!playing) PlayIcon()
    }
}

@Composable
fun PlayIcon(modifier: Modifier = Modifier) {
    Icon(
        Icons.Filled.PlayArrow,
        contentDescription = null,
        tint = Color.White,
        modifier = modifier.size(64.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(12.dp),
    )
}

@Composable
fun VideoFailed(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onRetry, modifier = modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)) {
        Text(
            stringResource(R.string.video_failed) + " " + stringResource(DesignR.string.retry),
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
fun VideoProblem.text(maxSeconds: Int): String = when (this) {
    VideoProblem.UNREADABLE -> stringResource(R.string.video_unreadable)
    VideoProblem.FORMAT -> stringResource(R.string.video_format)
    VideoProblem.TOO_LONG -> pluralStringResource(R.plurals.video_too_long, maxSeconds, maxSeconds)
    VideoProblem.TOO_LARGE -> stringResource(R.string.video_too_large, LocalVideo.MAX_MEGABYTES)
}
