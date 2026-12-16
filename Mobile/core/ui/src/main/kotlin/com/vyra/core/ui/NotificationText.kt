package com.vyra.core.ui

import android.content.res.Resources
import com.vyra.core.data.NotificationKind
import com.vyra.core.data.NotificationKind.COMMUNITY_COMMENT
import com.vyra.core.data.NotificationKind.COMMUNITY_JOIN_APPROVED
import com.vyra.core.data.NotificationKind.COMMUNITY_JOIN_REQUEST
import com.vyra.core.data.NotificationKind.MISSION_COMPLETED

/** One sentence in the app's language, the same in the list and on the lock screen. */
fun NotificationKind.text(resources: Resources, actor: String, community: String, mission: String): String = when (this) {
    COMMUNITY_JOIN_REQUEST, COMMUNITY_COMMENT -> resources.getString(sentence, actor, community)
    COMMUNITY_JOIN_APPROVED -> resources.getString(sentence, community)
    MISSION_COMPLETED -> resources.getString(sentence, mission)
    else -> resources.getString(sentence, actor)
}

private val NotificationKind.sentence
    get() = when (this) {
        NotificationKind.MESSAGE -> R.string.notify_message
        NotificationKind.MESSAGE_REQUEST -> R.string.notify_message_request
        NotificationKind.FOLLOW -> R.string.notify_follow
        NotificationKind.FOLLOW_REQUEST -> R.string.notify_follow_request
        NotificationKind.FOLLOW_ACCEPTED -> R.string.notify_follow_accepted
        NotificationKind.LIKE -> R.string.notify_like
        NotificationKind.COMMENT -> R.string.notify_comment
        NotificationKind.REPLY -> R.string.notify_reply
        NotificationKind.COMMENT_LIKE -> R.string.notify_comment_like
        NotificationKind.REPOST -> R.string.notify_repost
        NotificationKind.MENTION -> R.string.notify_mention
        NotificationKind.COMMENT_MENTION -> R.string.notify_comment_mention
        NotificationKind.TAG -> R.string.notify_tag
        NotificationKind.TAG_REQUEST -> R.string.notify_tag_request
        NotificationKind.STORY_REACTION -> R.string.notify_story_reaction
        COMMUNITY_JOIN_REQUEST -> R.string.notify_community_join_request
        COMMUNITY_JOIN_APPROVED -> R.string.notify_community_join_approved
        COMMUNITY_COMMENT -> R.string.notify_community_comment
        NotificationKind.LIVE_STARTED -> R.string.notify_live_started
        NotificationKind.OPPORTUNITY_RESPONSE -> R.string.notify_opportunity_response
        MISSION_COMPLETED -> R.string.notify_mission_completed
    }
