package com.vyra.feature.create

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaFormat
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.ExperimentalMimeTypeApi
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.vyra.core.data.LocalVideo
import java.io.File

internal enum class CameraProblem { UNAVAILABLE, PHOTO_FAILED, VIDEO_FAILED }

/** The phone's camera while [CameraScreen] is open. Used from the main thread only. */
internal class CameraSession(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val maxSeconds: Int,
    private val newFile: (isVideo: Boolean) -> File,
    private val onCaptured: (uri: String) -> Unit,
) {
    var surface by mutableStateOf<SurfaceRequest?>(null)
        private set
    var canFlip by mutableStateOf(false)
        private set
    var hasFlash by mutableStateOf(false)
        private set
    var flash by mutableStateOf(false)
        private set
    var takingPhoto by mutableStateOf(false)
        private set
    var recording by mutableStateOf(false)
        private set
    var seconds by mutableFloatStateOf(0f)
        private set
    var problem by mutableStateOf<CameraProblem?>(null)
        private set

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var photo: ImageCapture? = null
    private var video: VideoCapture<Recorder>? = null
    private var current: Recording? = null

    /** Set when a recording is stopped to throw it away. */
    private var discard = false
    private var closed = false
    private var watched: LiveData<CameraState>? = null
    private val main = ContextCompat.getMainExecutor(context)

    private val states = Observer<CameraState> { state ->
        // Another app, or a call, can have the camera; it comes back by itself when it's free.
        if (state.error != null) {
            problem = CameraProblem.UNAVAILABLE
        } else if (state.type == CameraState.Type.OPEN && problem == CameraProblem.UNAVAILABLE) {
            problem = null
        }
    }

    /** The screen stays upright; a photo or video made with the phone on its side is saved that way. */
    private val tilt = object : OrientationEventListener(context) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN || recording) return
            val rotation = when (degrees) {
                in 45 until 135 -> Surface.ROTATION_270
                in 135 until 225 -> Surface.ROTATION_180
                in 225 until 315 -> Surface.ROTATION_90
                else -> Surface.ROTATION_0
            }
            photo?.targetRotation = rotation
            video?.targetRotation = rotation
        }
    }

    suspend fun open(front: Boolean, forVideo: Boolean) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (_: IllegalStateException) {
            problem = CameraProblem.UNAVAILABLE
            return
        }
        if (closed) return
        this.provider = provider
        val back = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val selfie = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        canFlip = back && selfie
        val selector = if ((front && selfie) || !back) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        flash = false
        problem = null
        release()
        val shape = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO))
        val preview = Preview.Builder().setResolutionSelector(shape.build()).build()
        preview.setSurfaceProvider { surface = it }
        try {
            val capture = if (forVideo) {
                videoCapture().also { video = it }
            } else {
                // More than is uploaded in the end, and much quicker than the camera's largest.
                shape.setResolutionStrategy(ResolutionStrategy(PHOTO_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                ImageCapture.Builder().setResolutionSelector(shape.build()).build().also { photo = it }
            }
            camera = provider.bindToLifecycle(owner, selector, preview, capture).also { opened ->
                hasFlash = opened.cameraInfo.hasFlashUnit()
                watched = opened.cameraInfo.cameraState.also { it.observe(owner, states) }
            }
        } catch (_: IllegalArgumentException) {
            problem = CameraProblem.UNAVAILABLE
        } catch (_: IllegalStateException) {
            problem = CameraProblem.UNAVAILABLE
        }
        if (tilt.canDetectOrientation()) tilt.enable()
    }

    @OptIn(ExperimentalMimeTypeApi::class)
    private fun videoCapture(): VideoCapture<Recorder> {
        val recorder = Recorder.Builder()
            // The server makes smaller versions anyway; more would only take longer to upload.
            .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)))
            .setTargetVideoEncodingBitRate(VIDEO_BITS)
            // Every phone can make these. Left to choose, some record sound in telephone quality.
            .setVideoMimeType(MediaFormat.MIMETYPE_VIDEO_AVC)
            .setAudioMimeType(MediaFormat.MIMETYPE_AUDIO_AAC)
            .setTargetAudioEncodingBitRate(AUDIO_BITS)
            .build()
        return VideoCapture.Builder(recorder).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
    }

    fun toggleFlash() {
        flash = !flash
        // A light that stays on for videos, and a flash for photos.
        if (video != null) camera?.cameraControl?.enableTorch(flash)
        photo?.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }

    fun takePhoto() {
        val capture = photo ?: return
        if (takingPhoto) return
        takingPhoto = true
        problem = null
        val file = newFile(false)
        val options = ImageCapture.OutputFileOptions.Builder(file)
            // A selfie looks like its preview.
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = camera?.cameraInfo?.lensFacing == CameraSelector.LENS_FACING_FRONT })
            .build()
        capture.takePicture(
            options,
            main,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    takingPhoto = false
                    if (!closed) onCaptured(file.uri)
                }

                override fun onError(exception: ImageCaptureException) {
                    takingPhoto = false
                    problem = CameraProblem.PHOTO_FAILED
                }
            },
        )
    }

    /** With sound only if the microphone is allowed. */
    @SuppressLint("MissingPermission")
    fun startRecording() {
        val capture = video ?: return
        if (current != null) return
        problem = null
        seconds = 0f
        discard = false
        val file = newFile(true)
        // Just under the limit: the last frame may still take it over.
        val options = FileOutputOptions.Builder(file).setDurationLimitMillis(maxSeconds * 1000L - 300)
            .setFileSizeLimit(LocalVideo.MAX_MEGABYTES * 1024L * 1024)
            .build()
        val pending = capture.output.prepareRecording(context, options)
        if (context.allows(Manifest.permission.RECORD_AUDIO)) pending.withAudioEnabled()
        recording = true
        current = pending.start(main) { event ->
            when (event) {
                is VideoRecordEvent.Status -> seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000f
                is VideoRecordEvent.Finalize -> finished(event, file)
                else -> Unit
            }
        }
    }

    fun stopRecording() {
        current?.stop()
    }

    fun discardRecording() {
        discard = true
        current?.stop()
    }

    private fun finished(event: VideoRecordEvent.Finalize, file: File) {
        recording = false
        current = null
        when {
            discard || closed -> file.delete()
            event.error in USABLE && file.length() > 0 -> onCaptured(file.uri)
            else -> {
                file.delete()
                problem = CameraProblem.VIDEO_FAILED
            }
        }
    }

    fun close() {
        closed = true
        current?.stop()
        tilt.disable()
        release()
    }

    private fun release() {
        watched?.removeObserver(states)
        watched = null
        photo = null
        video = null
        camera = null
        surface = null
        provider?.unbindAll()
    }

    private val File.uri get() = "file://$absolutePath"

    private companion object {
        val PHOTO_SIZE = Size(2560, 1440)
        const val VIDEO_BITS = 6_000_000
        const val AUDIO_BITS = 128_000

        /** It ended early, but what was recorded is whole: at a limit, or because the app was left. */
        val USABLE = setOf(
            VideoRecordEvent.Finalize.ERROR_NONE,
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE,
            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE,
        )
    }
}

internal fun Context.allows(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
