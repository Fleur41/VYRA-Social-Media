package com.vyra.core.push

import android.content.Intent
import com.vyra.core.data.Destination

/** What a tapped notification opens, and which one in the app's list it was. */
data class OpenedNotification(val destination: Destination, val id: String?)

private const val SCREEN = "vyra.screen"
private const val TARGET = "vyra.target"
private const val NOTIFICATION = "vyra.notification"

internal fun Intent.putNotification(opened: OpenedNotification): Intent {
    val (screen, target) = when (val it = opened.destination) {
        is Destination.Chat -> "chat" to it.id
        is Destination.Post -> "post" to it.id
        is Destination.Person -> "person" to it.username
        Destination.FollowRequests -> "requests" to ""
        Destination.Notifications -> "notifications" to ""
        is Destination.Mission -> "mission" to it.enrollmentId
        Destination.Missions -> "missions" to ""
    }
    return putExtra(SCREEN, screen).putExtra(TARGET, target).putExtra(NOTIFICATION, opened.id)
}

/** `null` if the app wasn't opened from a notification. */
fun Intent.openedNotification(): OpenedNotification? {
    val target = getStringExtra(TARGET).orEmpty()
    val destination = when (getStringExtra(SCREEN)) {
        // Other apps can start this one too, so what they send is checked like anything typed in.
        "chat" -> target.takeIf(ID::matches)?.let(Destination::Chat)
        "post" -> target.takeIf(ID::matches)?.let(Destination::Post)
        "person" -> target.takeIf(USERNAME::matches)?.let(Destination::Person)
        "requests" -> Destination.FollowRequests
        "notifications" -> Destination.Notifications
        "mission" -> target.takeIf(ID::matches)?.let(Destination::Mission)
        "missions" -> Destination.Missions
        else -> null
    }
    return destination?.let { OpenedNotification(it, getStringExtra(NOTIFICATION)?.takeIf(ID::matches)) }
}

private val ID = Regex("[0-9a-fA-F-]{36}")
private val USERNAME = Regex("[A-Za-z0-9._]{1,30}")
