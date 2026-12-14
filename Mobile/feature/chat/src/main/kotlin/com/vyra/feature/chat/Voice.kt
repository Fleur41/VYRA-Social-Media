@file:OptIn(UnstableApi::class)

package com.vyra.feature.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.vyra.core.data.ChatRepository
import com.vyra.core.data.MediaCache
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import java.util.Locale

/** A voice note being recorded, or one that's ready to send. */
sealed interface Recording {
    data class Running(val file: File, val startedAt: Long) : Recording

    data class Done(val file: File, val seconds: Double) : Recording
}

/** Records voice notes as AAC in an M4A file, as the server accepts. */
@Stable
class VoiceRecorder internal constructor(private val context: Context) {
    private var recorder: MediaRecorder? = null

    // Then the recorder has already stopped by itself.
    private var reachedLongest = false

    var recording: Recording? by mutableStateOf(null)
        private set

    /** Seconds recorded so far, for the clock on screen. */
    var elapsed by mutableLongStateOf(0L)
        internal set

    /** The last recording was too short to keep. */
    var wasTooShort by mutableStateOf(false)
        internal set

    /** `false` if the microphone couldn't be used. */
    fun start(file: File): Boolean {
        if (recording != null) return true
        wasTooShort = false
        @Suppress("DEPRECATION")
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
        return try {
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(BIT_RATE)
                setAudioSamplingRate(SAMPLE_RATE)
                setMaxDuration(ChatRepository.MAX_VOICE_SECONDS * 1000)
                // At the longest a voice note can be, it stops and waits to be sent.
                setOnInfoListener { _, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                        reachedLongest = true
                        stop()
                    }
                }
                setOutputFile(file.path)
                prepare()
                start()
            }
            this.recorder = recorder
            reachedLongest = false
            elapsed = 0
            recording = Recording.Running(file, SystemClock.elapsedRealtime())
            true
        } catch (_: IOException) {
            recorder.release()
            file.delete()
            false
        } catch (_: RuntimeException) {
            // What it throws when the microphone is busy or not allowed.
            recorder.release()
            file.delete()
            false
        }
    }

    /** Keeps what was recorded, unless it's too short to be worth sending. */
    fun stop(): Recording.Done? {
        val running = recording as? Recording.Running ?: return recording as? Recording.Done
        val seconds = (SystemClock.elapsedRealtime() - running.startedAt) / 1000.0
        val saved = release()
        recording = if (saved && seconds >= MIN_SECONDS) {
            Recording.Done(running.file, seconds.coerceAtMost(ChatRepository.MAX_VOICE_SECONDS.toDouble()))
        } else {
            wasTooShort = saved
            running.file.delete()
            null
        }
        return recording as? Recording.Done
    }

    /** Throws the recording away. */
    fun cancel() {
        release()
        when (val now = recording) {
            is Recording.Running -> now.file.delete()
            is Recording.Done -> now.file.delete()
            null -> Unit
        }
        recording = null
    }

    /** Hands the recording over to be sent; the repository deletes it afterwards. */
    fun take(): Recording.Done? = (recording as? Recording.Done).also { if (it != null) recording = null }

    private fun release(): Boolean {
        val recorder = recorder ?: return false
        this.recorder = null
        return try {
            recorder.stop()
            true
        } catch (_: RuntimeException) {
            // Stopped before anything was recorded, or it had stopped at the longest already.
            reachedLongest
        } finally {
            recorder.release()
        }
    }

    private companion object {
        const val BIT_RATE = 64_000
        const val SAMPLE_RATE = 44_100
        const val MIN_SECONDS = 1.0
    }
}

/** Stops recording when the app goes to the background, and keeps what was said so far. */
@Composable
fun rememberVoiceRecorder(): VoiceRecorder {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorder(context.applicationContext) }
    val running = recorder.recording as? Recording.Running
    LaunchedEffect(running) {
        while (running != null) {
            recorder.elapsed = (SystemClock.elapsedRealtime() - running.startedAt) / 1000
            delay(250)
        }
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { recorder.stop() } }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    return recorder
}

/** Plays one voice note at a time in a chat. */
@Stable
class VoicePlayer internal constructor(private val context: Context) {
    private var player: ExoPlayer? = null

    /** Which message is playing or paused. */
    var current: String? by mutableStateOf(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set

    /** From 0 to 1. */
    var progress by mutableFloatStateOf(0f)
        private set

    /** Seconds played. */
    var position by mutableLongStateOf(0L)
        private set

    /** Plays it, or pauses it if it's playing. */
    fun toggle(key: String, url: String) {
        val player = player ?: create().also { player = it }
        if (current == key) {
            when {
                player.isPlaying -> player.pause()
                player.playbackState == Player.STATE_ENDED -> {
                    player.seekTo(0)
                    player.play()
                }
                else -> player.play()
            }
            return
        }
        current = key
        hasFailed = false
        progress = 0f
        position = 0
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    private fun create(): ExoPlayer {
        // Voice notes are private: they come through the signed-in download, never from the cache.
        val sources = DefaultMediaSourceFactory(MediaCache.of(context).videoSource(PRIVATE))
        return ExoPlayer.Builder(context).setMediaSourceFactory(sources).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            addListener(
                object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        this@VoicePlayer.isPlaying = playing
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) {
                            progress = 0f
                            position = 0
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        hasFailed = true
                    }
                },
            )
        }
    }

    internal fun tick() {
        val player = player ?: return
        if (player.duration > 0 && player.playbackState != Player.STATE_ENDED) {
            progress = (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f)
            position = player.currentPosition / 1000
        }
    }

    fun pause() {
        player?.pause()
    }

    internal fun release() {
        player?.release()
        player = null
        current = null
        isPlaying = false
    }

    private companion object {
        /** Any address of a chat attachment: they're all private. */
        const val PRIVATE = "/messages/attachments/"
    }
}

@Composable
fun rememberVoicePlayer(): VoicePlayer {
    val context = LocalContext.current
    val player = remember { VoicePlayer(context.applicationContext) }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            player.tick()
            delay(200)
        }
        player.tick()
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { player.pause() } }
    DisposableEffect(Unit) { onDispose { player.release() } }
    return player
}

/** "1:05". */
internal fun duration(seconds: Long): String = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
