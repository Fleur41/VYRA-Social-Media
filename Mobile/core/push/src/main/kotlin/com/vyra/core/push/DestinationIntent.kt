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
        is Destination.Post -> (if (it.comments) "post_comments" else "post") to it.id
        is Destination.Person -> "person" to it.username
        Destination.FollowRequests -> "requests" to ""
        Destination.TagReview -> "tag_review" to ""
        Destination.Notifications -> "notifications" to ""
        is Destination.Mission -> "mission" to it.enrollmentId
        Destination.Missions -> "missions" to ""
        is Destination.Community -> "community" to it.slug
        is Destination.CommunityPost -> "community_post" to it.id
        is Destination.JoinRequests -> "join_requests" to it.slug
        is Destination.Opportunity -> "opportunity" to it.id
        Destination.DataExport -> "data_export" to ""
        Destination.AccountStatus -> "account_status" to ""
        is Destination.Live -> "live" to it.id
        is Destination.Call -> (if (it.answer) "call_answer" else "call") to it.id
    }
    return putExtra(SCREEN, screen).putExtra(TARGET, target).putExtra(NOTIFICATION, opened.id)
}

/** `null` if the app wasn't opened from a notification. */
fun Intent.openedNotification(): OpenedNotification? {
    val target = getStringExtra(TARGET).orEmpty()
    val destination = when (getStringExtra(SCREEN)) {
        // Other apps can start this one too, so what they send is checked like anything typed in.
        "chat" -> target.takeIf(ID::matches)?.let(Destination::Chat)
        "post" -> target.takeIf(ID::matches)?.let { Destination.Post(it) }
        "post_comments" -> target.takeIf(ID::matches)?.let { Destination.Post(it, comments = true) }
        "person" -> target.takeIf(USERNAME::matches)?.let(Destination::Person)
        "requests" -> Destination.FollowRequests
        "tag_review" -> Destination.TagReview
        "notifications" -> Destination.Notifications
        "mission" -> target.takeIf(ID::matches)?.let(Destination::Mission)
        "missions" -> Destination.Missions
        "community" -> target.takeIf(SLUG::matches)?.let(Destination::Community)
        "community_post" -> target.takeIf(ID::matches)?.let(Destination::CommunityPost)
        "join_requests" -> target.takeIf(SLUG::matches)?.let(Destination::JoinRequests)
        "opportunity" -> target.takeIf(ID::matches)?.let(Destination::Opportunity)
        "data_export" -> Destination.DataExport
        "account_status" -> Destination.AccountStatus
        "live" -> target.takeIf(ID::matches)?.let(Destination::Live)
        "call" -> target.takeIf(ID::matches)?.let { Destination.Call(it) }
        "call_answer" -> target.takeIf(ID::matches)?.let { Destination.Call(it, answer = true) }
        else -> null
    }
    return destination?.let { OpenedNotification(it, getStringExtra(NOTIFICATION)?.takeIf(ID::matches)) }
}

internal val ID = Regex("[0-9a-fA-F-]{36}")
internal val USERNAME = Regex("[A-Za-z0-9._]{1,30}")
private val SLUG = Regex("[a-z0-9-]{3,50}")
