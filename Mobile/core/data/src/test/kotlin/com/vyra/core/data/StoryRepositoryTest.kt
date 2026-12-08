package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.MessageDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.ReactionDto
import com.vyra.core.network.StoryApi
import com.vyra.core.network.StoryDto
import com.vyra.core.network.StoryReplyDto
import com.vyra.core.network.StoryViewerDto
import com.vyra.core.network.TrayEntryDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

private val amina = UserDto("1", "amina", "Amina", null, false)

private fun story(id: String) = StoryDto(
    id = id, author = amina, mediaUrl = "https://x/$id.jpg", mediaType = "image", caption = "", altText = "",
    audience = "followers", allowReactions = true, allowReplies = true, processingStatus = "ready", createdAt = "2026-12-08T09:00:00Z",
    viewerHasSeen = false, viewerReaction = null, isOwn = false, viewCount = null,
)

private class FakeStoryApi : StoryApi {
    var tray: suspend () -> List<TrayEntryDto> = { listOf(TrayEntryDto(amina, true)) }
    val paths = mutableListOf<String>()
    var sent = ""

    override suspend fun tray() = tray.invoke()
    override suspend fun stories(path: String): PageDto<StoryDto> {
        paths += path
        return if (paths.size == 1) {
            PageDto("https://elsewhere.example/api/v1/users/amina/stories/?cursor=2", listOf(story("a")))
        } else {
            PageDto(null, listOf(story("b")))
        }
    }
    override suspend fun create(body: RequestBody): StoryDto {
        sent = Buffer().also(body::writeTo).readUtf8()
        return story("new")
    }
    override suspend fun delete(id: String) = Unit
    override suspend fun markViewed(id: String) = Unit
    override suspend fun react(id: String, body: ReactionDto) = body
    override suspend fun unreact(id: String) = Unit
    override suspend fun reply(id: String, body: StoryReplyDto): MessageDto = error("unused")
    override suspend fun viewers(path: String): PageDto<StoryViewerDto> = error("unused")
}

@OptIn(ExperimentalCoroutinesApi::class)
class StoryRepositoryTest {
    private val api = FakeStoryApi()
    private val stories = DefaultStoryRepository(api, ApiCaller(Moshi.Builder().build()))

    @Test fun `loads every page of someone's stories, on our own server only`() = runTest {
        val result = stories.stories("amina") as Outcome.Success
        assertEquals(listOf("a", "b"), result.data.map { it.id })
        assertEquals(listOf("api/v1/users/amina/stories/", "/api/v1/users/amina/stories/?cursor=2"), api.paths)
    }

    @Test fun `an answer that arrives after signing out is dropped`() = runTest {
        val answer = CompletableDeferred<List<TrayEntryDto>>()
        api.tray = { answer.await() }
        launch { stories.refreshPeople() }
        runCurrent()
        stories.clear()
        answer.complete(listOf(TrayEntryDto(amina, true)))
        runCurrent()
        assertEquals(emptyList<StoryPerson>(), stories.people.value)
    }

    @Test fun `a video story is sent with its details and shows its progress`() = runTest {
        val bytes = ByteArray(200_000) { 'x'.code.toByte() }
        val video = LocalVideo("video/quicktime", bytes.size.toLong(), 3.0) { ByteArrayInputStream(bytes) }
        val progress = mutableListOf<Float>()
        stories.shareVideo(video, StoryDetails(" Hi ", "A cat", closeFriendsOnly = true)) { progress += it }
        assertTrue("filename=\"video.mov\"" in api.sent)
        assertTrue("Content-Type: video/quicktime" in api.sent)
        assertTrue("\r\n\r\nHi\r\n" in api.sent && "\r\n\r\nclose_friends\r\n" in api.sent)
        assertEquals(progress.sorted(), progress)
        assertEquals(1f, progress.last())
        // The new story shows on Home without reloading it.
        assertEquals("amina", stories.people.value.single().user.username)
    }

    @Test fun `videos the server would refuse are found before uploading`() {
        fun problem(type: String = "video/mp4", size: Long = 1, seconds: Double = 60.0) =
            LocalVideo(type, size, seconds) { ByteArrayInputStream(ByteArray(0)) }.problem(maxSeconds = 60)
        assertNull(problem())
        assertEquals(VideoProblem.FORMAT, problem(type = "video/3gpp"))
        assertEquals(VideoProblem.TOO_LONG, problem(seconds = 60.5))
        assertEquals(VideoProblem.TOO_LARGE, problem(size = 201L * 1024 * 1024))
    }
}
