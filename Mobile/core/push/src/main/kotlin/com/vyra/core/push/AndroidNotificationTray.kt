package com.vyra.core.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vyra.core.data.Destination
import com.vyra.core.data.NotificationKind
import com.vyra.core.data.NotificationTray
import com.vyra.core.designsystem.R as DesignR
import com.vyra.core.ui.text
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

internal enum class Channel(val id: String, val label: Int, val importance: Int) {
    MESSAGES("messages", R.string.channel_messages, NotificationManagerCompat.IMPORTANCE_HIGH),
    ACTIVITY("social", R.string.channel_activity, NotificationManagerCompat.IMPORTANCE_DEFAULT),
    GENERAL("general", R.string.channel_general, NotificationManagerCompat.IMPORTANCE_DEFAULT),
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
        val text = kind?.text(context.resources, actor, push["community"].orEmpty(), push["mission"].orEmpty())
            ?: context.getString(R.string.data_export_ready).takeIf { exportReady }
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
            ?: Destination.DataExport.takeIf { exportReady }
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
            NotificationChannelCompat.Builder(it.id, it.importance).setName(context.getString(it.label)).build()
        },
    )

    override fun clearChat(chatId: String) = manager.cancel("conv-$chatId", ID)

    override fun clearActivity() = manager.activeNotifications
        .filter { it.tag?.startsWith(ACTIVITY) == true }
        .forEach { manager.cancel(it.tag, it.id) }

    override fun clearAll() = manager.cancelAll()

    private companion object {
        const val ID = 1
        const val ACTIVITY = "activity-"
        const val DATA_EXPORT = "data_export"
        const val BRAND = 0xFF6C3AF3.toInt()
    }
}
