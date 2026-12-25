package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.AppConfig
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.ChatSocket
import com.vyra.core.network.LiveApi
import com.vyra.core.network.LiveChatSettingDto
import com.vyra.core.network.LiveCommentBodyDto
import com.vyra.core.network.LiveCommentDto
import com.vyra.core.network.LiveEvent
import com.vyra.core.network.LiveJoinDto
import com.vyra.core.network.LiveSessionDto
import com.vyra.core.network.LiveTimeDto
import com.vyra.core.network.LiveViewerDto
import com.vyra.core.network.NewLiveDto
import com.vyra.core.network.Paths
import com.vyra.core.network.UserDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import javax.inject.Inject

enum class LiveStatus { SCHEDULED, LIVE, ENDED }

enum class LiveAudience(internal val api: String) {
    PUBLIC("public"),
    FOLLOWERS("followers"),
    COMMUNITY("community"),
}

enum class LiveEndReason { HOST, MODERATOR, TIMEOUT, NOT_STARTED, OTHER }

data class Live(
    val id: String,
    val host: User,
    val title: String,
    val audience: LiveAudience,
    val communityName: String?,
    val status: LiveStatus,
    val scheduledFor: Instant?,
    val startedAt: Instant?,
    /** `null` while it hasn't ended. */
    val endReason: LiveEndReason?,
    val chatEnabled: Boolean,
    val viewerCount: Int,
    /** The most people watching at once. */
    val peakViewers: Int,
    /** The server's words about recording and keeping chat, shown before watching or going live. */
    val recordingNotice: String,
    /** The person asked to be told before it starts. */
    val hasReminder: Boolean = false,
) {
    /** Has a time and hasn't started. Without a time, it's only being set up. */
    val isPlanned get() = status == LiveStatus.SCHEDULED && scheduledFor != null
}

/** A live, and a short-lived pass to its video. */
data class LivePass(val live: Live, val url: String, val token: String)

data class LiveComment(val id: String, val author: User, val body: String, val createdAt: Instant)

sealed interface LiveUpdate {
    data class Changed(val live: Live) : LiveUpdate
    data class Commented(val comment: LiveComment) : LiveUpdate
    data class CommentRemoved(val commentId: String) : LiveUpdate

    /** The host removed this person: they can't come back to this live. */
    data object Removed : LiveUpdate
}

interface LiveRepository {
    /** [community] is a slug; `null` for every live the person can watch. */
    fun onAir(community: String?): Flow<PagingData<Live>>

    /** Planned ones, soonest first. */
    fun comingUp(community: String?): Flow<PagingData<Live>>

    suspend fun live(id: String): Outcome<Live>

    /** Set up, not yet on air. [community] is the slug, for a community live; [startsAt] is `null` to start right away. */
    suspend fun create(
        title: String,
        audience: LiveAudience,
        chatEnabled: Boolean,
        community: String?,
        startsAt: Instant?,
    ): Outcome<Live>
    suspend fun reschedule(id: String, startsAt: Instant): Outcome<Live>

    /** A viewer's, for a planned live: shortly before it, and when it starts. */
    suspend fun setReminder(id: String, on: Boolean): Outcome<Live>
    suspend fun cancel(id: String): Outcome<Unit>

    /** The host goes on air, or back on after losing the connection. */
    suspend fun start(id: String): Outcome<LivePass>
    suspend fun end(id: String): Outcome<Live>
    suspend fun setChat(id: String, enabled: Boolean): Outcome<Live>

    suspend fun join(id: String): Outcome<LivePass>
    suspend fun leave(id: String): Outcome<Unit>

    fun viewers(id: String): Flow<PagingData<User>>
    suspend fun removeViewer(id: String, username: String): Outcome<Unit>

    /** The newest [LATEST_COMMENTS], oldest first. */
    suspend fun comments(id: String): Outcome<List<LiveComment>>
    suspend fun comment(id: String, body: String): Outcome<LiveComment>
    suspend fun deleteComment(commentId: String): Outcome<Unit>

    /** What happens in this live while the app is open. */
    fun updates(id: String): Flow<LiveUpdate>

    companion object {
        const val LATEST_COMMENTS = 100
        const val MAX_COMMENT = 300
    }
}

internal class DefaultLiveRepository @Inject constructor(
    private val api: LiveApi,
    private val caller: ApiCaller,
    private val socket: ChatSocket,
    config: AppConfig,
) : LiveRepository {
    // Socket events carry links without the server's name.
    private val base = config.baseUrl.toHttpUrl()
    private fun UserDto.mapped() = toUser().let { it.copy(avatarUrl = it.avatarUrl?.let { url -> base.resolve(url)?.toString() }) }

    override fun onAir(community: String?) = apiPager(caller, Paths.lives(planned = false, community), api::lives) { it.toLive() }
    override fun comingUp(community: String?) = apiPager(caller, Paths.lives(planned = true, community), api::lives) { it.toLive() }

    override suspend fun live(id: String) = caller.call { api.live(id) }.map { it.toLive() }

    override suspend fun create(title: String, audience: LiveAudience, chatEnabled: Boolean, community: String?, startsAt: Instant?) =
        caller.call { api.create(NewLiveDto(title.trim(), audience.api, chatEnabled, community, startsAt?.toString())) }.map { it.toLive() }

    override suspend fun reschedule(id: String, startsAt: Instant) =
        caller.call { api.reschedule(id, LiveTimeDto(startsAt.toString())) }.map { it.toLive() }

    override suspend fun setReminder(id: String, on: Boolean) =
        caller.call { if (on) api.addReminder(id) else api.removeReminder(id) }.map { it.toLive() }

    override suspend fun cancel(id: String) = caller.call { api.cancel(id) }

    override suspend fun start(id: String) = caller.call { api.start(id) }.map { it.toPass() }
    override suspend fun end(id: String) = caller.call { api.end(id) }.map { it.toLive() }
    override suspend fun setChat(id: String, enabled: Boolean) =
        caller.call { api.setChat(id, LiveChatSettingDto(enabled)) }.map { it.toLive() }

    override suspend fun join(id: String) = caller.call { api.join(id) }.map { it.toPass() }
    override suspend fun leave(id: String) = caller.call { api.leave(id) }

    override fun viewers(id: String) = apiPager(caller, Paths.liveViewers(id), api::viewers) { it: LiveViewerDto -> it.user.toUser() }
    override suspend fun removeViewer(id: String, username: String) = caller.call { api.removeViewer(id, username) }

    override suspend fun comments(id: String) = caller.call {
        // Oldest first from the server; a live chat only needs the end of it.
        val latest = ArrayDeque<LiveCommentDto>()
        var path: String? = Paths.liveComments(id)
        var pages = 0
        while (path != null && pages < MAX_PAGES) {
            val page = api.comments(path)
            page.results.forEach {
                latest.addLast(it)
                if (latest.size > LiveRepository.LATEST_COMMENTS) latest.removeFirst()
            }
            path = page.nextPath
            pages++
        }
        latest.toList()
    }.map { comments -> comments.map { it.toComment() } }

    override suspend fun comment(id: String, body: String) =
        caller.call { api.comment(id, LiveCommentBodyDto(body.trim())) }.map { it.toComment() }

    override suspend fun deleteComment(commentId: String) = caller.call { api.deleteComment(commentId) }

    override fun updates(id: String): Flow<LiveUpdate> = socket.liveEvents
        .filter { it.sessionId == id }
        .map { event ->
            when (event) {
                is LiveEvent.Updated -> LiveUpdate.Changed(event.session.toLive())
                is LiveEvent.Comment -> LiveUpdate.Commented(event.comment.toComment())
                is LiveEvent.CommentRemoved -> LiveUpdate.CommentRemoved(event.commentId)
                is LiveEvent.Removed -> LiveUpdate.Removed
            }
        }

    private fun LiveCommentDto.toComment() = LiveComment(id, author.mapped(), body, instant(createdAt))

    private fun LiveSessionDto.toLive() = Live(
        id = id,
        host = host.mapped(),
        title = title,
        audience = LiveAudience.entries.find { it.api == audience } ?: LiveAudience.PUBLIC,
        communityName = community?.name,
        status = when (status) {
            "live" -> LiveStatus.LIVE
            "ended" -> LiveStatus.ENDED
            else -> LiveStatus.SCHEDULED
        },
        scheduledFor = scheduledFor?.let(::instant),
        startedAt = startedAt?.let(::instant),
        endReason = when {
            status != "ended" -> null
            endReason == "host" -> LiveEndReason.HOST
            endReason == "moderator" -> LiveEndReason.MODERATOR
            endReason == "timeout" -> LiveEndReason.TIMEOUT
            endReason == "not_started" -> LiveEndReason.NOT_STARTED
            else -> LiveEndReason.OTHER
        },
        chatEnabled = chatEnabled,
        viewerCount = viewerCount,
        peakViewers = peakViewers,
        recordingNotice = recording.notice,
        hasReminder = viewerRemind,
    )

    private fun LiveJoinDto.toPass() = LivePass(session.toLive(), credentials.url, credentials.token)

    private companion object {
        const val MAX_PAGES = 10
    }
}
