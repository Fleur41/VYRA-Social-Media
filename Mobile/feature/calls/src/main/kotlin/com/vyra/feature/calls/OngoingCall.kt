package com.vyra.feature.calls

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps a call going while the app is in the background, with a notification to come back or hang up. */
interface OngoingCall {
    fun show(name: String, video: Boolean)
    fun hide()

    /** "Hang up" in the notification. */
    val hangUps: Flow<Unit>
}

@Singleton
internal class AndroidOngoingCall @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : OngoingCall {
    internal val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val hangUps = requests.asSharedFlow()

    override fun show(name: String, video: Boolean) {
        val intent = Intent(context, CallService::class.java).putExtra(NAME, name).putExtra(VIDEO, video)
        // Only allowed while the app is on screen, which it is when a call starts or is answered.
        runCatching { ContextCompat.startForegroundService(context, intent) }
    }

    override fun hide() {
        context.stopService(Intent(context, CallService::class.java))
    }

    companion object {
        const val NAME = "vyra.call_name"
        const val VIDEO = "vyra.call_video"
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal interface OngoingCallModule {
    @Binds fun ongoing(ongoing: AndroidOngoingCall): OngoingCall
}

@AndroidEntryPoint
internal class CallService : Service() {
    @Inject lateinit var ongoing: AndroidOngoingCall

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HANG_UP) {
            ongoing.requests.tryEmit(Unit)
            return START_NOT_STICKY
        }
        val name = intent?.getStringExtra(AndroidOngoingCall.NAME).orEmpty()
        val video = intent?.getBooleanExtra(AndroidOngoingCall.VIDEO, false) == true
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.call_channel_ongoing))
                .build(),
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val hangUp = PendingIntent.getService(
            this,
            1,
            Intent(this, CallService::class.java).setAction(HANG_UP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val person = Person.Builder().setName(name.ifEmpty { getString(R.string.call_voice) }).build()
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(name)
            .setContentText(getString(if (video) R.string.call_video else R.string.call_voice))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(open)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangUp).setIsVideo(video))
            .build()
        val camera = video && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        try {
            ServiceCompat.startForeground(this, ID, notification, types(camera))
        } catch (_: RuntimeException) {
            // Android refused, e.g. because the app had already left the screen; the call goes on while it can.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun types(camera: Boolean): Int {
        // Before Android 10, a service has no types; before 11, only these.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (camera) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        return types
    }

    private companion object {
        const val CHANNEL = "ongoing_call"
        const val ID = 7
        const val HANG_UP = "com.vyra.feature.calls.HANG_UP"
    }
}
