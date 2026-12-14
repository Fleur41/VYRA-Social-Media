package com.vyra.feature.reels

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostTool
import com.vyra.core.data.PostToolsRepository
import com.vyra.core.data.ShareChannel
import com.vyra.core.data.ToolAccess
import com.vyra.core.data.User
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant

private fun reel(id: String, own: Boolean = false) = Post(
    id = id, author = User("u", "ben", "Ben", null, false), caption = "Habari", mentions = emptyList(), media = emptyList(),
    original = null, commentsEnabled = true, location = "", likeCount = 0, likedBy = emptyList(), commentCount = 0,
    isLiked = false, isSaved = false, followsAuthor = false, isOwn = own, isEdited = false, createdAt = Instant.EPOCH,
)

/** Only what the reels screen asks for when it opens; anything else would be a surprise. */
private inline fun <reified T : Any> stub(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
    if (method.name == "reels") flowOf(PagingData.empty<Post>()) else error(method.name)
} as T

private class FakeTools : PostToolsRepository {
    var tools: Outcome<Map<PostTool, ToolAccess>> = Outcome.Success(mapOf(PostTool.TRANSLATE to ToolAccess.ALLOWED))
    var toolsAnswer: CompletableDeferred<Unit>? = null
    var asked = 0
    var translated = 0
    var translation: Outcome<String> = Outcome.Success("Hello")
    var download: Outcome<Int> = Outcome.Success(1)

    override suspend fun tools(postId: String): Outcome<Map<PostTool, ToolAccess>> {
        asked++
        toolsAnswer?.await()
        return tools
    }
    override suspend fun download(postId: String, audioOnly: Boolean) = download
    override suspend fun shareLink(postId: String, channel: ShareChannel) = Outcome.Success("vyra://posts/$postId")
    override suspend fun translateCaption(postId: String) = translation.also { translated++ }
    override suspend fun similar(postId: String): Outcome<List<Post>> = Outcome.Success(emptyList())
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReelsViewModelTest {
    private val tools = FakeTools()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun model() = ReelsViewModel(stub<PostRepository>(), stub<PeopleRepository>(), tools)

    @Test fun `the sheet asks the server about someone else's reel, never about your own`() {
        val model = model()
        model.openSheet(reel("r1", own = true))
        assertEquals(0, tools.asked)
        assertNull(model.sheet.value!!.tools)
        model.openSheet(reel("r2"))
        assertEquals(ToolAccess.ALLOWED, model.sheet.value!!.access(PostTool.TRANSLATE))
        assertEquals(ToolAccess.HIDDEN, model.sheet.value!!.access(PostTool.DOWNLOAD_MEDIA))
    }

    @Test fun `a late answer for a reel no longer open is dropped, and a failure can be retried`() {
        val model = model()
        val answer = CompletableDeferred<Unit>()
        tools.toolsAnswer = answer
        model.openSheet(reel("r1"))
        tools.toolsAnswer = null
        tools.tools = Outcome.Failure(AppError.Offline)
        model.openSheet(reel("r2"))
        answer.complete(Unit)
        assertEquals("r2", model.sheet.value!!.post.id)
        assertTrue(model.sheet.value!!.failed)
        tools.tools = Outcome.Success(emptyMap())
        model.retryTools()
        assertFalse(model.sheet.value!!.failed)
        assertEquals(emptyMap<PostTool, ToolAccess>(), model.sheet.value!!.tools)
    }

    @Test fun `translating once, then switching back and forth without asking again`() {
        val model = model()
        val r1 = reel("r1")
        model.openSheet(r1)
        model.translate(r1)
        assertNull(model.sheet.value)
        assertEquals(ReelsViewModel.Translation("Hello", shown = true), model.translations.value["r1"])
        model.translate(r1)
        assertFalse(model.translations.value["r1"]!!.shown)
        model.translate(r1)
        assertTrue(model.translations.value["r1"]!!.shown)
        assertEquals(1, tools.translated)
    }

    @Test fun `a failed translation leaves the caption alone and says why`() {
        tools.translation = Outcome.Failure(AppError.Api(503, "translation_unavailable", "Down"))
        val model = model()
        model.translate(reel("r1"))
        assertNull(model.translations.value["r1"])
        assertEquals(503, ((model.notice.value as ReelsViewModel.Notice.Failed).error as AppError.Api).status)
    }

    @Test fun `downloads and copied links are confirmed`() {
        val model = model()
        model.download(reel("r1"), audioOnly = true)
        assertEquals(ReelsViewModel.Notice.Downloading(1, audioOnly = true), model.notice.value)
        model.noticeShown()
        var copied = ""
        model.share(reel("r1"), ShareChannel.COPY_LINK) { copied = it }
        assertEquals("vyra://posts/r1", copied)
        assertEquals(ReelsViewModel.Notice.LinkCopied, model.notice.value)
        model.noticeShown()
        model.share(reel("r1"), ShareChannel.EXTERNAL) {}
        assertNull(model.notice.value)
    }
}
