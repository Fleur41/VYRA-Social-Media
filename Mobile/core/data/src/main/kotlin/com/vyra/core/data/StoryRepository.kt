package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.HighlightChangeDto
import com.vyra.core.network.HighlightDto
import com.vyra.core.network.NewHighlightDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ReactionDto
import com.vyra.core.network.StoryApi
import com.vyra.core.network.StoryArchiveSettingDto
import com.vyra.core.network.StoryIdsDto
import com.vyra.core.network.StoryDto
import com.vyra.core.network.StoryReplyDto
import com.vyra.core.network.storyUpload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.RequestBody
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Someone with stories right now. */
data class StoryPerson(val user: User, val hasUnseen: Boolean)

data class Story(
    val id: String,
    val author: User,
    val mediaUrl: String?,
    val isVideo: Boolean,
    val videoStatus: VideoStatus,
    val caption: String,
    val altText: String,
    val forCloseFriends: Boolean,
    val allowReactions: Boolean,
    val allowReplies: Boolean,
    val createdAt: Instant,
    val isSeen: Boolean,
    /** Your own reaction. */
    val reaction: String?,
    val isOwn: Boolean,
    val viewCount: Int,
)

data class StoryViewer(val user: User, val reaction: String?)

data class StoryDetails(
    val caption: String,
    val altText: String,
    val closeFriendsOnly: Boolean,
    /** Sending the same one again never makes a second story. */
    val clientId: String = "",
)

/** The ring around someone's photo on their profile. */
enum class StoryRing {
    NONE,

    /** At least one you haven't watched. */
    UNSEEN,
    SEEN,
}

/** A circle on a profile that keeps stories past their day. */
data class Highlight(val id: String, val title: String, val coverUrl: String?, val storyCount: Int)

/** A highlight with the stories you may watch in it, in order. */
data class HighlightStories(val id: String, val title: String, val stories: List<Story>)

/**
 * Which stories there are is never saved on the phone: they end after a day and can be taken back, so
 * the server is asked every time.
 */
interface StoryRepository {
    /** You first if you have stories, then the people you follow, unseen ones first. */
    val people: StateFlow<List<StoryPerson>>
    suspend fun refreshPeople(): Outcome<Unit>

    /** Oldest first, the order to watch them in. */
    suspend fun stories(username: String): Outcome<List<Story>>
    suspend fun markSeen(story: Story): Outcome<Unit>

    /** `null` takes the reaction back. */
    suspend fun react(id: String, emoji: String?): Outcome<Unit>

    /** A message to the author. Sending again with the same [clientId] never makes a second one. */
    suspend fun reply(id: String, text: String, clientId: String): Outcome<Unit>
    suspend fun delete(id: String): Outcome<Unit>

    /** Whether to show a ring on [username]'s profile. Your own stories count as seen. */
    suspend fun ring(username: String): Outcome<StoryRing>

    /** Goes up whenever you change a highlight, so profiles show it. */
    val highlightChanges: StateFlow<Int>
    suspend fun highlights(username: String): Outcome<List<Highlight>>
    suspend fun highlight(id: String): Outcome<HighlightStories>

    /** The first story is the cover. Answers with the new highlight's id. */
    suspend fun createHighlight(title: String, storyIds: List<String>): Outcome<String>
    suspend fun changeHighlight(id: String, title: String, storyIds: List<String>): Outcome<Unit>
    suspend fun deleteHighlight(id: String): Outcome<Unit>
    suspend fun addToHighlight(id: String, storyId: String): Outcome<Unit>
    suspend fun removeFromHighlight(id: String, storyId: String): Outcome<Unit>

    /** Your stories past their day that are still kept, newest first. */
    fun archive(): Flow<PagingData<Story>>

    /** On: all your stories are kept after their day, only for you. Off: only those in a highlight. */
    suspend fun isArchiveOn(): Outcome<Boolean>
    suspend fun setArchive(on: Boolean): Outcome<Unit>

    /** Only for your own stories. */
    fun viewers(id: String): Flow<PagingData<StoryViewer>>
    suspend fun sharePhoto(jpeg: ByteArray, details: StoryDetails): Outcome<Unit>
    suspend fun shareVideo(video: LocalVideo, details: StoryDetails, onProgress: (Float) -> Unit): Outcome<Unit>

    /** Forgets everything when someone signs out. */
    fun clear()

    companion object {
        /** The most used of the reactions the server accepts. */
        val REACTIONS = listOf("❤️", "😂", "😮", "😢", "🔥", "👏")
        const val MAX_HIGHLIGHT_TITLE = 30
        const val MAX_HIGHLIGHT_STORIES = 100
    }
}

@Singleton
internal class DefaultStoryRepository @Inject constructor(
    private val api: StoryApi,
    private val caller: ApiCaller,
) : StoryRepository {
    private val _people = MutableStateFlow(emptyList<StoryPerson>())
    override val people: StateFlow<List<StoryPerson>> = _people.asStateFlow()

    // Goes up on signing out, so an answer still on its way can't show the last person's stories.
    @Volatile private var session = 0

    override suspend fun refreshPeople(): Outcome<Unit> {
        val asked = session
        return caller.call { api.tray() }.map { tray ->
            if (asked == session) _people.value = tray.map { StoryPerson(it.user.toUser(), it.hasUnseen) }
        }
    }

    override suspend fun stories(username: String): Outcome<List<Story>> = caller.call {
        val stories = mutableListOf<StoryDto>()
        var path: String? = Paths.stories(username)
        while (path != null) {
            val page: PageDto<StoryDto> = api.stories(path)
            stories += page.results
            path = page.nextPath
        }
        stories.map { it.toStory() }
    }

    override suspend fun markSeen(story: Story) = caller.call { api.markViewed(story.id) }

    override suspend fun react(id: String, emoji: String?) =
        caller.call { if (emoji == null) api.unreact(id) else api.react(id, ReactionDto(emoji)) }.map { }

    override suspend fun reply(id: String, text: String, clientId: String) =
        caller.call { api.reply(id, StoryReplyDto(text.trim(), clientId)) }.map { }

    override suspend fun delete(id: String) = caller.call { api.delete(id) }.refreshing()

    override suspend fun ring(username: String): Outcome<StoryRing> = caller.call { api.stories(Paths.stories(username)) }
        .map { page ->
            when {
                page.results.isEmpty() -> StoryRing.NONE
                // The first page (30, oldest first) is enough for anyone but the busiest.
                page.results.any { !it.viewerHasSeen && !it.isOwn } -> StoryRing.UNSEEN
                else -> StoryRing.SEEN
            }
        }

    private val _highlightChanges = MutableStateFlow(0)
    override val highlightChanges: StateFlow<Int> = _highlightChanges.asStateFlow()

    override suspend fun highlights(username: String) = caller.call { api.highlights(username) }.map { list ->
        list.map(HighlightDto::toHighlight)
    }

    override suspend fun highlight(id: String) = caller.call { api.highlight(id) }.map { dto ->
        HighlightStories(dto.id, dto.title, dto.stories.map { it.toStory() })
    }

    override suspend fun createHighlight(title: String, storyIds: List<String>) =
        caller.call { api.createHighlight(NewHighlightDto(title.trim(), storyIds, storyIds.firstOrNull())) }
            .map { it.id }.changed()

    override suspend fun changeHighlight(id: String, title: String, storyIds: List<String>) =
        caller.call { api.changeHighlight(id, HighlightChangeDto(title.trim(), storyIds, storyIds.firstOrNull())) }
            .map { }.changed()

    override suspend fun deleteHighlight(id: String) = caller.call { api.deleteHighlight(id) }.changed()

    override suspend fun addToHighlight(id: String, storyId: String) =
        caller.call { api.addToHighlight(id, StoryIdsDto(listOf(storyId))) }.map { }.changed()

    override suspend fun removeFromHighlight(id: String, storyId: String) =
        caller.call { api.removeFromHighlight(id, storyId) }.changed()

    private fun <T> Outcome<T>.changed() = also { if (it is Outcome.Success) _highlightChanges.value++ }

    override fun archive() = apiPager(caller, Paths.STORY_ARCHIVE, api::archive) { it.toStory() }

    override suspend fun isArchiveOn() = caller.call { api.archiveSetting() }.map { it.archiveStories == true }

    override suspend fun setArchive(on: Boolean) = caller.call { api.setArchive(StoryArchiveSettingDto(on)) }.map { }

    override fun viewers(id: String) =
        apiPager(caller, Paths.storyViewers(id), api::viewers) { StoryViewer(it.user.toUser(), it.reaction) }

    override suspend fun sharePhoto(jpeg: ByteArray, details: StoryDetails) =
        share(storyUpload(jpeg, details.caption.trim(), details.altText.trim(), details.audience, details.clientId))

    override suspend fun shareVideo(video: LocalVideo, details: StoryDetails, onProgress: (Float) -> Unit) =
        share(storyUpload(video.body(onProgress), details.caption.trim(), details.altText.trim(), details.audience, details.clientId))

    private suspend fun share(body: RequestBody) = caller.call { api.create(body) }.map { }.refreshing()

    override fun clear() {
        session++
        _people.value = emptyList()
    }

    private suspend fun Outcome<Unit>.refreshing() = also { if (it is Outcome.Success) refreshPeople() }

    private val StoryDetails.audience get() = if (closeFriendsOnly) CLOSE_FRIENDS else "followers"

    private fun StoryDto.toStory() = Story(
        id = id,
        author = author.toUser(),
        mediaUrl = mediaUrl,
        isVideo = mediaType == "video",
        videoStatus = VideoStatus.of(processingStatus),
        caption = caption,
        altText = altText,
        forCloseFriends = audience == CLOSE_FRIENDS,
        allowReactions = allowReactions,
        allowReplies = allowReplies,
        createdAt = instant(createdAt),
        isSeen = viewerHasSeen,
        reaction = viewerReaction,
        isOwn = isOwn,
        viewCount = viewCount ?: 0,
    )

    private companion object {
        const val CLOSE_FRIENDS = "close_friends"
    }
}

private fun HighlightDto.toHighlight() = Highlight(id, title, coverUrl.takeIf { coverMediaType == "image" }, storyCount)

