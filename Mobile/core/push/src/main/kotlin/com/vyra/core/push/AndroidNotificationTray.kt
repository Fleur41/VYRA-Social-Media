package com.vyra.core.push

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.vyra.core.data.Destination
import com.vyra.core.data.NotificationKind
import com.vyra.core.data.NotificationTray
import com.vyra.core.data.Upload
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.ui.text
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.OffsetDateTime
import java.util.Date
import javax.inject.Inject

internal enum class Channel(val id: String, val label: Int, val importance: Int) {
    MESSAGES("messages", R.string.channel_messages, NotificationManagerCompat.IMPORTANCE_HIGH),
    ACTIVITY("social", R.string.channel_activity, NotificationManagerCompat.IMPORTANCE_DEFAULT),
    GENERAL("general", R.string.channel_general, NotificationManagerCompat.IMPORTANCE_DEFAULT),

    /** Without a sound: it's there for as long as something is sent. */
    UPLOADS("uploads", R.string.channel_uploads, NotificationManagerCompat.IMPORTANCE_LOW),

    /** Rings like the phone does, with its ringtone. */
    CALLS("calls", R.string.channel_calls, NotificationManagerCompat.IMPORTANCE_HIGH),
}

/** What a reminder is about; `null` for every other push. */
internal fun reminderTarget(push: Map<String, String>): Destination? = when (push["type"]) {
    "live_reminder" -> push["live_session_id"]?.let(Destination::Live)
    "opportunity_reminder" -> push["opportunity_id"]?.let(Destination::Opportunity)
    "mission_reminder" -> push["enrollment_id"]?.let(Destination::Mission)
    else -> null
}

internal class AndroidNotificationTray @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : NotificationTray {
    private val manager = NotificationManagerCompat.from(context)

    /** [push] is what the server sent: ids and names, never what someone wrote. */
    fun show(push: Map<String, String>) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (needsPermission && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val kind = NotificationKind.of(push["type"])
        val actor = push["actor"].orEmpty()
        val exportReady = push["type"] == DATA_EXPORT
        val moderation = push["type"] == MODERATION
        val text = kind?.text(context.resources, actor, push["community"].orEmpty(), push["mission"].orEmpty())
            ?: context.getString(R.string.data_export_ready).takeIf { exportReady }
            ?: context.getString(R.string.account_update).takeIf { moderation }
            ?: liveReminder(push, actor)
            ?: push["body"] ?: return
        // Reminders have their own title; "VYRA" would only repeat the app's name.
        val title = push["group"] ?: push["title"]?.takeIf { it != context.getString(DesignR.string.app_brand) }
        val channel = Channel.entries.find { it.id == push["channel"] } ?: Channel.GENERAL
        // Only what the app's own list shows goes away when that list is opened.
        val tag = push["tag"] ?: push["notification_id"]?.let { ACTIVITY + it } ?: "${push["type"]}-$actor"
        val destination = Destination.of(
            kind,
            actor.ifEmpty { null },
            push["post_id"],
            push["conversation_id"],
            community = push["community_slug"],
            communityPostId = push["community_post_id"],
            opportunityId = push["opportunity_id"],
            liveId = push["live_session_id"],
        )
            ?: reminderTarget(push)
            ?: Destination.DataExport.takeIf { exportReady }
            ?: Destination.AccountStatus.takeIf { moderation }
            ?: Destination.Notifications

        createChannels()
        val notification = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle(title ?: text)
            .setContentText(if (title == null) null else text)
            .setCategory(if (channel == Channel.MESSAGES) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_SOCIAL)
            .setContentIntent(open(tag, OpenedNotification(destination, push["notification_id"])))
            .setAutoCancel(true)
            .build()
        manager.notify(tag, ID, notification)
    }

    /** With the time in this phone's zone. Without an actor, it's the person's own live. */
    private fun liveReminder(push: Map<String, String>, actor: String): String? {
        if (push["type"] != LIVE_REMINDER) return null
        val startsAt = push["starts_at"]?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() } ?: return null
        val time = DateFormat.getTimeFormat(context).format(Date.from(startsAt.toInstant()))
        return if (actor.isEmpty()) {
            context.getString(R.string.push_own_live_soon, time)
        } else {
            context.getString(R.string.push_live_soon, actor, time)
        }
    }

    private fun open(tag: String, opened: OpenedNotification): PendingIntent {
        val intent = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            .setPackage(null)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putNotification(opened)
            // Intents that differ only in their extras count as the same one.
            .setIdentifierCompat(tag)
        return PendingIntent.getActivity(
            context, tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun Intent.setIdentifierCompat(value: String) =
        apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) identifier = value }

    /** Also gives them their new names when the app's language changes. */
    fun createChannels() = manager.createNotificationChannelsCompat(
        Channel.entries.map {
            NotificationChannelCompat.Builder(it.id, it.importance).setName(context.getString(it.label)).apply {
                if (it == Channel.CALLS) {
                    val ringing = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), ringing)
                    setVibrationEnabled(true)
                }
            }.build()
        },
    )

    override fun clearChat(chatId: String) = manager.cancel("conv-$chatId", ID)

    /**
     * Rings for a call while the app is closed: over the lock screen where Android allows it, otherwise as
     * a banner. It stops by itself when the server would stop ringing.
     */
    fun showCall(callId: String, caller: String, isVideo: Boolean) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (needsPermission && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannels()
        val tag = callTag(callId)
        val open = open(tag, OpenedNotification(Destination.Call(callId), null))
        val answer = open("$tag-answer", OpenedNotification(Destination.Call(callId, answer = true), null))
        val decline = PendingIntent.getBroadcast(
            context,
            "$tag-decline".hashCode(),
            Intent(context, CallDeclineReceiver::class.java).putExtra(CallDeclineReceiver.CALL_ID, callId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val person = Person.Builder().setName(caller).setImportant(true).build()
        val notification = NotificationCompat.Builder(context, Channel.CALLS.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle(caller)
            .setContentText(context.getString(if (isVideo) R.string.push_incoming_video_call else R.string.push_incoming_voice_call))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setTimeoutAfter(RING_MS)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer).setIsVideo(isVideo))
            .build()
            // The ringtone goes on until someone answers, not just once.
            .apply { flags = flags or Notification.FLAG_INSISTENT }
        manager.notify(tag, ID, notification)
    }

    /** [percent] is `null` while there's nothing to count. */
    fun uploading(upload: Upload, percent: Int?): Notification {
        createChannels()
        return NotificationCompat.Builder(context, Channel.UPLOADS.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle(context.getString(R.string.push_uploading))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(upload.creation.id))
            .build()
    }

    fun showUploadFailed(upload: Upload) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (needsPermission && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannels()
        val notification = NotificationCompat.Builder(context, Channel.GENERAL.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND)
            .setContentTitle(context.getString(R.string.push_upload_failed))
            .setContentText(context.getString(R.string.push_upload_failed_body))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(openApp(upload.creation.id))
            .setAutoCancel(true)
            .build()
        manager.notify("upload-${upload.creation.id}", ID, notification)
    }

    /** Where it was left: the bar with the uploads is above the tabs. */
    private fun openApp(id: String): PendingIntent = PendingIntent.getActivity(
        context,
        id.hashCode(),
        checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)),
        PendingIntent.FLAG_IMMUTABLE,
    )

    override fun clearCall(callId: String) = manager.cancel(callTag(callId), ID)

    private fun callTag(callId: String) = "call-$callId"

    override fun clearActivity() = manager.activeNotifications
        .filter { it.tag?.startsWith(ACTIVITY) == true }
        .forEach { manager.cancel(it.tag, it.id) }

    override fun clearAll() = manager.cancelAll()

    private companion object {
        const val ID = 1
        const val ACTIVITY = "activity-"
        const val DATA_EXPORT = "data_export"
        const val MODERATION = "moderation"
        const val LIVE_REMINDER = "live_reminder"
        const val BRAND = 0xFF6C3AF3.toInt()

        /** As long as the server lets a call ring (`CALL_RING_SECONDS`). */
        const val RING_MS = 45_000L
    }
}
