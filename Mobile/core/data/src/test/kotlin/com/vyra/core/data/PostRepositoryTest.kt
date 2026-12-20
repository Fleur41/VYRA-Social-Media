package com.vyra.core.data

import androidx.paging.PagingSource
import androidx.paging.testing.asSnapshot
import androidx.room.Room
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.database.VyraDatabase
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommentDto
import com.vyra.core.network.AltTextEditDto
import com.vyra.core.network.LikeStateDto
import com.vyra.core.network.RepostStateDto
import com.vyra.core.network.MediaDto
import com.vyra.core.network.NewCommentDto
import com.vyra.core.network.NewPostDto
import com.vyra.core.network.NewReelDto
import com.vyra.core.network.NewTagDto
import com.vyra.core.network.PostIdsDto
import com.vyra.core.network.RemovedDto
import com.vyra.core.network.MyCommentDto
import com.vyra.core.network.CommentIdsDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import com.vyra.core.network.SoundChangeDto
import com.vyra.core.network.SoundDto
import com.vyra.core.network.PostDto
import com.vyra.core.network.PostEditDto
import com.vyra.core.network.RenditionDto
import com.vyra.core.network.UserDto
import com.vyra.core.network.ViewsDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

private fun post(id: String) = PostDto(
    id = id, author = UserDto("1", "amina", "Amina", null, false), caption = "Post $id", mentions = emptyList(),
    media = emptyList(), repostOf = null, commentsEnabled = true, locationName = "", likeCount = 3,
    likedBy = emptyList(), commentCount = 0, viewerHasLiked = false, viewerHasSaved = false, isOwn = false,
    editedAt = null, createdAt = "2026-12-08T09:00:00.123456Z",
)

private fun video(status: String) = MediaDto(
    id = "v", url = "https://x/v.mp4?sig=1", thumbnailUrl = "https://x/v.jpg", mediaType = "video", altText = "",
    width = 1080, height = 1920, processingStatus = status,
    renditions = listOf(RenditionDto("720p", "https://x/v720.mp4"), RenditionDto("480p", "https://x/v480.mp4")),
)

private class FakePostApi : PostApi {
    val requested = mutableListOf<String>()
    val views = mutableListOf<ViewsDto>()
    var pages: (String) -> PageDto<PostDto> = { PageDto(null, emptyList()) }
    var onLike: suspend (Boolean) -> LikeStateDto = { LikeStateDto(it, if (it) 10 else 9) }

    override suspend fun posts(path: String) = pages(path).also { requested += path }
    override suspend fun post(id: String) = com.vyra.core.data.post(id)
    override suspend fun delete(id: String) = Unit
    override suspend fun upload(body: RequestBody): MediaDto = error("unused")
    override suspend fun describe(id: String, body: AltTextEditDto): MediaDto = error("unused")
    override suspend fun repost(id: String): PostDto = error("unused")
    override suspend fun unrepost(id: String): RepostStateDto = error("unused")
    var edited: PostEditDto? = null
    override suspend fun edit(id: String, body: PostEditDto) = post(id).copy(caption = body.caption ?: "kept", isOwn = true, isArchived = body.isArchived == true).also { edited = body }
    var created: NewPostDto? = null
    override suspend fun create(body: NewPostDto) = post("new").copy(caption = body.caption, isOwn = true).also { created = body }
    override suspend fun sound(id: String): SoundDto = error("unused")
    override suspend fun changeSound(id: String, body: SoundChangeDto): SoundDto = error("unused")
    var reelBody: NewReelDto? = null
    override suspend fun createReel(body: NewReelDto) =
        post("reel").copy(caption = body.caption, isOwn = true, media = listOf(video("pending"))).also { reelBody = body }
    override suspend fun recordViews(body: ViewsDto) {
        views += body
    }
    override suspend fun like(id: String) = onLike(true)
    override suspend fun unlike(id: String) = onLike(false)
    var onSave: () -> Unit = { throw IOException() }
    override suspend fun save(id: String) = onSave()
    override suspend fun unsave(id: String) = Unit
    val unliked = mutableListOf<Int>()
    override suspend fun unhide(id: String) = Unit
    override suspend fun removeLikes(body: PostIdsDto): RemovedDto = RemovedDto(body.postIds.size).also { unliked += body.postIds.size }
    override suspend fun clearViewed() = RemovedDto(1)
    override suspend fun myComments(path: String): PageDto<MyCommentDto> = error("unused")
    override suspend fun removeComments(body: CommentIdsDto): RemovedDto = error("unused")
    override suspend fun hide(id: String) = Unit
    override suspend fun comments(path: String): PageDto<CommentDto> = error("unused")
    override suspend fun comment(postId: String, body: NewCommentDto): CommentDto = error("unused")
    override suspend fun deleteComment(id: String) = Unit
    override suspend fun approveComment(id: String): CommentDto = error("unused")
    override suspend fun likeComment(id: String) = LikeStateDto(true, 1)
    override suspend fun unlikeComment(id: String) = LikeStateDto(false, 0)
}

@RunWith(RobolectricTestRunner::class)
class PostRepositoryTest {
    private val database = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(),
        VyraDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val api = FakePostApi()
    private val moshi = Moshi.Builder().build()
    private val posts = DefaultPostRepository(api, ApiCaller(moshi), database.postDao(), scope, moshi)

    @After fun close() {
        scope.cancel()
        database.close()
    }

    private fun refusal(code: Int) = HttpException(
        Response.error<Any>(code, """{"error":{"code":"x","message":"No","details":{}}}""".toResponseBody()),
    )

    private suspend fun home() = posts.home().asSnapshot { scrollTo(50) }.map { it.id }

    @Test fun `follows pages in order, without repeats, on our own server only`() = runBlocking {
        api.pages = { path ->
            if ("page=2" in path) {
                PageDto(null, listOf(post("b"), post("c")))
            } else {
                PageDto("https://elsewhere.example/api/v1/feed/?page=2", listOf(post("a"), post("b")))
            }
        }
        assertEquals(listOf("a", "b", "c"), home())
        assertEquals(setOf("api/v1/feed/?refresh=1", "/api/v1/feed/?page=2"), api.requested.toSet())
    }

    @Test fun `an archived post leaves the lists but its own screen keeps it`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"), post("b"))) }
        home()
        assertEquals(Outcome.Success(Unit), posts.setArchived("a", true))
        assertEquals(PostEditDto(null, null, null, null, null, null, isArchived = true), api.edited)
        assertEquals(true, posts.post("a").first()?.isArchived)
        val feed = database.postDao().page("home").load(PagingSource.LoadParams.Refresh(null, 10, false))
        assertEquals(listOf("b"), (feed as PagingSource.LoadResult.Page).data.map { it.id })
    }

    @Test fun `saving puts a post first on the Saved page and unsaving takes it off, not out of other lists`() = runBlocking {
        api.pages = { path -> PageDto(null, if (path == Paths.SAVED) listOf(post("b")) else listOf(post("a"), post("b"))) }
        home()
        posts.saved().asSnapshot()
        assertEquals(Outcome.Failure(AppError.Offline), posts.setSaved("a", true))
        assertEquals(listOf("b"), cached("saved"))
        api.onSave = { }
        posts.setSaved("a", true)
        assertEquals(listOf("a", "b"), cached("saved"))
        posts.setSaved("b", false)
        assertEquals(listOf("a"), cached("saved"))
        posts.setSaved("b", true)
        assertEquals(listOf("b", "a"), cached("saved"))
        assertEquals(listOf("a", "b"), cached("home"))
    }

    @Test fun `unliking in bulk is sent in parts and shows everywhere`() = runBlocking {
        val many = List(150) { post("p$it").copy(viewerHasLiked = true) }
        api.pages = { PageDto(null, many) }
        home()
        posts.liked().asSnapshot { scrollTo(149) }
        assertEquals(Outcome.Success(Unit), posts.unlikeAll(many.map { it.id }))
        assertEquals(listOf(100, 50), api.unliked)
        assertEquals(emptyList<String>(), cached("liked"))
        val shown = posts.post("p0").first()!!
        assertFalse(shown.isLiked)
        assertEquals(2, shown.likeCount)
    }

    @Test fun `taking back Not interested and clearing what was watched empty those lists only`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"), post("b"))) }
        home()
        posts.watched().asSnapshot()
        posts.notInterested().asSnapshot()
        posts.showAgain(listOf("a"))
        posts.clearWatched()
        assertEquals(listOf("b"), cached("not_interested"))
        assertEquals(emptyList<String>(), cached("watched"))
        assertEquals(listOf("a", "b"), cached("home"))
    }

    private suspend fun cached(list: String): List<String> {
        val page = database.postDao().page(list).load(PagingSource.LoadParams.Refresh(null, 20, false))
        return (page as PagingSource.LoadResult.Page).data.map { it.id }
    }

    @Test fun `an edit sends only what changed, shows everywhere, and keeps a reel's sound`() = runBlocking {
        val sound = SoundDto("s", "Song", UserDto("1", "amina", "Amina", null, false), allowReuse = true, allowDownload = false, useCount = 1)
        api.pages = { PageDto(null, listOf(post("a").copy(kind = "reel", audio = sound))) }
        home()
        posts.edit("a", PostChanges(caption = " New "))
        assertEquals(PostEditDto("New", null, null, null, null, null), api.edited)
        val shown = posts.post("a").first()
        assertEquals("New", shown?.caption)
        assertEquals("s", shown?.sound?.id)
    }

    @Test fun `a list we may no longer see leaves the cache`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"))) }
        posts.postsOf("amina").asSnapshot()
        assertEquals("a", posts.post("a").first()?.id)
        api.pages = { throw refusal(403) }
        runCatching { posts.postsOf("amina").asSnapshot() }
        assertNull(posts.post("a").first())
    }

    @Test fun `being offline keeps the cache`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"))) }
        home()
        api.pages = { throw IOException() }
        runCatching { home() }
        assertEquals("a", posts.post("a").first()?.id)
    }

    @Test fun `a like shows before the server answers, then takes its count`() = runBlocking {
        posts.refresh("a")
        val answer = CompletableDeferred<LikeStateDto>()
        api.onLike = { answer.await() }
        val like = async(Dispatchers.Default) { posts.setLiked("a", true) }
        val shown = posts.post("a").first { it!!.isLiked }!!
        assertEquals(4, shown.likeCount)
        answer.complete(LikeStateDto(true, 12))
        assertEquals(Outcome.Success(Unit), like.await())
        assertEquals(12, posts.post("a").first()!!.likeCount)
    }

    @Test fun `a like or save that fails goes back`() = runBlocking {
        posts.refresh("a")
        api.onLike = { throw IOException() }
        assertEquals(Outcome.Failure(AppError.Offline), posts.setLiked("a", true))
        assertEquals(Outcome.Failure(AppError.Offline), posts.setSaved("a", true))
        val after = posts.post("a").first()!!
        assertFalse(after.isLiked)
        assertFalse(after.isSaved)
        assertEquals(3, after.likeCount)
    }

    @Test fun `a like is sent even when the screen closes`() = runBlocking {
        posts.refresh("a")
        val started = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<LikeStateDto>()
        api.onLike = {
            started.complete(Unit)
            answer.await()
        }
        val screen = async(Dispatchers.Default) { posts.setLiked("a", true) }
        started.await()
        screen.cancel()
        answer.complete(LikeStateDto(true, 20))
        assertTrue(posts.post("a").first { it!!.likeCount == 20 }!!.isLiked)
    }

    @Test fun `a new post goes first and a deleted one disappears`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"))) }
        home()
        api.pages = { throw IOException() }
        posts.create("Hello", emptyList(), PostOptions(allowDownloads = true, location = " Diani "))
        assertEquals(true, api.created?.allowDownloads)
        assertEquals("Diani", api.created?.locationName)
        val source = database.postDao().page("home")
        val page = source.load(PagingSource.LoadParams.Refresh(null, 20, false))
            as PagingSource.LoadResult.Page
        assertEquals(listOf("new", "a"), page.data.map { it.id })
        posts.delete("new")
        assertNull(posts.post("new").first())
    }

    @Test fun `a new reel shows first on Home while its video is prepared`() = runBlocking {
        api.pages = { PageDto(null, listOf(post("a"))) }
        home()
        assertEquals(Outcome.Success(Unit), posts.createReel(" Hi ", "v", ReelOptions(allowDownloads = true, soundId = "s1", tags = listOf(NewTag("ben")))))
        assertEquals(NewReelDto("v", "Hi", "public", true, allowDownloads = true, audioId = "s1", tags = listOf(NewTagDto("ben", null, null, null))), api.reelBody)
        val reel = posts.post("reel").first()!!
        assertEquals("Hi", reel.caption)
        assertEquals(VideoStatus.PREPARING, reel.media.single().videoStatus)
        assertNull(reel.media.single().videoUrl)
    }

    @Test fun `a reel's sound comes with it, and a post has none`() {
        val sound = SoundDto("s1", "Original audio – amina", UserDto("u", "amina", "Amina", null, false), "r1", true, false, 4)
        assertEquals("Original audio – amina", post("r").copy(audio = sound).toPost().sound?.title)
        assertEquals("amina", post("r").copy(audio = sound).toPost().sound?.creator?.username)
        assertNull(post("p").toPost().sound)
    }

    @Test fun `a prepared video plays in a size for phones`() {
        assertEquals("https://x/v720.mp4", video("ready").toMedia().videoUrl)
        assertEquals("https://x/v.mp4?sig=1", video("ready").copy(renditions = emptyList()).toMedia().videoUrl)
        assertNull(video("failed").toMedia().videoUrl)
    }

    @Test fun `a post cached by an older version still opens`() {
        val old = moshi.adapter(PostDto::class.java).toJson(post("a").copy(media = listOf(video("ready"))))
            .replace(Regex(""","processing_status":.*?]"""), "").replace(""""viewer_follows_author":false,""", "")
        assertFalse("renditions" in old || "processing_status" in old || "follows" in old)
        val media = moshi.adapter(PostDto::class.java).fromJson(old)!!.toPost().media.single()
        assertEquals("https://x/v.mp4?sig=1", media.videoUrl)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `views are sent together, each once, by where they were seen`() = runTest {
        val posts = DefaultPostRepository(api, ApiCaller(moshi), database.postDao(), backgroundScope, moshi)
        listOf("a", "b", "a").forEach { posts.viewed(it, ViewSource.FEED) }
        posts.viewed("r", ViewSource.REELS)
        // Opened from the feed: it was already seen there.
        posts.viewed("b", ViewSource.PROFILE)
        advanceTimeBy(6_000)
        assertEquals(listOf(ViewsDto(listOf("a", "b"), "feed"), ViewsDto(listOf("r"), "reels")), api.views)
        api.views.clear()
        val many = (1..60).map { "p$it" }
        many.forEach { posts.viewed(it, ViewSource.FEED) }
        advanceTimeBy(6_000)
        assertEquals(listOf(many.take(50), many.drop(50)), api.views.map { it.postIds })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `what was just seen doesn't come back after clearing the list`() = runTest {
        val posts = DefaultPostRepository(api, ApiCaller(moshi), database.postDao(), backgroundScope, moshi)
        posts.viewed("a", ViewSource.FEED)
        posts.clearWatched()
        advanceTimeBy(6_000)
        assertEquals(emptyList<ViewsDto>(), api.views)
    }

    @Test fun `blocking someone removes their posts from every list`() = runBlocking {
        val other = post("b").copy(author = UserDto("2", "ben", "Ben", null, false))
        api.pages = { PageDto(null, listOf(post("a"), other)) }
        home()
        database.postDao().deleteByAuthor("1")
        assertNull(posts.post("a").first())
        assertEquals("b", posts.post("b").first()?.id)
    }
}
