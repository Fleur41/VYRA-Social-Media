package com.vyra.feature.create

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.AuriTools
import com.vyra.core.data.CaptionSuggestions
import com.vyra.core.data.CaptionTone
import com.vyra.core.data.PostIdea
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.Creation
import com.vyra.core.data.CreationKind
import com.vyra.core.data.CreationMedia
import com.vyra.core.data.CreationTag
import com.vyra.core.data.Kept
import com.vyra.core.data.Outbox
import com.vyra.core.data.Upload
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.ExploreFeed
import com.vyra.core.data.Post
import com.vyra.core.data.ProfileGrid
import com.vyra.core.data.PostChanges
import com.vyra.core.data.PostRepository
import com.vyra.core.data.PostOptions
import com.vyra.core.data.ReelOptions
import com.vyra.core.data.User
import com.vyra.core.data.ViewSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
import java.time.Instant

internal class FakePosts : PostRepository {
    val uploads = mutableListOf<String>()
    var failUpload: String? = null
    var created: List<String>? = null

    override suspend fun uploadPhoto(jpeg: ByteArray, altText: String): Outcome<String> {
        val uri = jpeg.decodeToString()
        if (uri == failUpload) return Outcome.Failure(AppError.Offline)
        uploads += "$uri:$altText"
        return Outcome.Success("id-$uri")
    }

    val described = mutableListOf<String>()
    var refuses: String? = null
    var refreshed = 0
    override suspend fun describe(mediaId: String, altText: String): Outcome<Unit> {
        if (mediaId == refuses) return Outcome.Failure(AppError.Offline)
        described += "$mediaId:$altText"
        return Outcome.Success(Unit)
    }

    var postOptions: PostOptions? = null
    override suspend fun create(caption: String, mediaIds: List<String>, options: PostOptions): Outcome<Unit> {
        created = mediaIds
        postOptions = options
        return Outcome.Success(Unit)
    }

    override suspend fun uploadVideo(video: LocalVideo, onProgress: (Float) -> Unit): Outcome<String> {
        uploads += "video"
        return Outcome.Success("id-video")
    }

    var reelResult: Outcome<Unit> = Outcome.Success(Unit)
    var reelOptions: ReelOptions? = null
    override suspend fun createReel(caption: String, mediaId: String, options: ReelOptions) =
        reelResult.also {
            reelOptions = options
            if (it is Outcome.Success) created = listOf(mediaId)
        }

    override fun viewed(id: String, source: ViewSource) = Unit
    override fun reels(): Flow<PagingData<Post>> = flowOf()
    override fun home(): Flow<PagingData<Post>> = flowOf()
    override fun postsOf(username: String, grid: ProfileGrid): Flow<PagingData<Post>> = flowOf()
    override fun explore(feed: ExploreFeed): Flow<PagingData<Post>> = flowOf()
    override fun search(query: String): Flow<PagingData<Post>> = flowOf()
    override fun hashtag(name: String): Flow<PagingData<Post>> = flowOf()
    var stored: Post? = null
    override fun post(id: String): Flow<Post?> = flowOf(stored)
    override fun archive(): Flow<PagingData<Post>> = flowOf(PagingData.empty())
    override fun saved(): Flow<PagingData<Post>> = flowOf(PagingData.empty())
    override fun liked(): Flow<PagingData<Post>> = flowOf(PagingData.empty())
    override fun watched(): Flow<PagingData<Post>> = flowOf(PagingData.empty())
    override fun notInterested(): Flow<PagingData<Post>> = flowOf(PagingData.empty())
    override suspend fun unlikeAll(ids: List<String>) = Outcome.Success(Unit)
    override suspend fun showAgain(ids: List<String>) = Outcome.Success(Unit)
    override suspend fun clearWatched() = Outcome.Success(Unit)
    override suspend fun setArchived(id: String, archived: Boolean) = Outcome.Success(Unit)
    var editResult: Outcome<Unit> = Outcome.Success(Unit)
    var edited: PostChanges? = null
    override suspend fun edit(id: String, changes: PostChanges) = editResult.also { edited = changes }
    override suspend fun refresh(id: String) = Outcome.Success(Unit).also { refreshed++ }
    override suspend fun setLiked(id: String, liked: Boolean) = Outcome.Success(Unit)
    override suspend fun setSaved(id: String, saved: Boolean) = Outcome.Success(Unit)
    override suspend fun setReposted(id: String, reposted: Boolean) = Outcome.Success(Unit)
    override suspend fun hide(id: String) = Outcome.Success(Unit)
    override suspend fun delete(id: String) = Outcome.Success(Unit)
}

internal class FakeTools : AuriTools {
    var result: Outcome<String> = Outcome.Success("A cat on a red sofa")
    val asked = mutableListOf<String>()
    override suspend fun captions(description: String, tone: CaptionTone) =
        Outcome.Success(CaptionSuggestions(listOf("One", "Two", "Three"), listOf("cats")))
    override suspend fun ideas(topic: String, days: Int) = Outcome.Success(List(days) { PostIdea(it + 1, "Idea ${it + 1}", "", "") })
    override suspend fun altText(mediaId: String): Outcome<String> {
        asked += mediaId
        return result
    }
}

/** Keeps what it's given, as the phone would. */
internal class FakeOutbox(vararg saved: Creation) : Outbox {
    val shared = mutableListOf<Creation>()
    val saved = saved.toMutableList()
    var answer: Kept = Kept.Done
    override val drafts: Flow<List<Creation>> = flowOf(this.saved)
    override val uploads: Flow<List<Upload>> = flowOf(emptyList())
    override suspend fun draft(id: String) = saved.find { it.id == id }
    override suspend fun saveDraft(creation: Creation) = answer.also { if (it == Kept.Done) saved += creation }
    override suspend fun share(creation: Creation) = answer.also { if (it == Kept.Done) shared += creation }
    override suspend fun retry(id: String) = Unit
    override suspend fun toDraft(id: String) = true
    override suspend fun delete(id: String) = Unit
    override suspend fun resume() = Unit
    override suspend fun clear() = Unit
    override suspend fun send(id: String, lastTry: Boolean) = true
}

internal val encoder = object : PhotoEncoder {
    override suspend fun encode(uri: String, maxSide: Int) = if (uri == "broken") null else uri.encodeToByteArray()
}

@OptIn(ExperimentalCoroutinesApi::class)
class CreateViewModelTest {
    @Test fun `a photo moves to where it's dropped`() {
        val photos = listOf("a", "b", "c")
        assertEquals(listOf("c", "a", "b"), photos.moving(0) { it == "c" })
        assertEquals(listOf("b", "c", "a"), photos.moving(9) { it == "a" })
        assertEquals(photos, photos.moving(1) { it == "b" })
        assertEquals(photos, photos.moving(1) { it == "gone" })
    }

    private val posts = FakePosts()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val tools = FakeTools()
    private val outbox = FakeOutbox()
    private fun create(outbox: FakeOutbox = this.outbox, draftId: String = "") = CreateViewModel(CreateRoute(draftId), outbox, posts, encoder, tools)
    private val model by lazy { create() }
    private val shared get() = outbox.shared.single()

    @Test fun `an empty post can't be shared, and leaving it asks nothing`() {
        model.onCaption("   ")
        assertFalse(model.state.value.hasChanges)
        model.share()
        assertTrue(outbox.shared.isEmpty())
    }

    @Test fun `photos keep their order and stop at ten, and nothing is uploaded here`() {
        model.addPhotos((1..12).map { "p$it" })
        model.share()
        assertEquals((1..10).map { "p$it" }, shared.media.map { it.uri })
        assertEquals(Keeping.DONE, model.state.value.keeping)
        assertTrue(posts.uploads.isEmpty())
    }

    @Test fun `the place, audience and switches go with the post`() {
        model.addPhotos(listOf("a"))
        model.onCaption("Hi")
        model.onLocation("Diani Beach")
        model.onAudience(Audience.FOLLOWERS)
        model.onAllowComments(false)
        model.onAllowDownloads(true)
        model.share()
        val expected = Creation(
            CreationKind.POST, shared.id, "Hi", listOf(CreationMedia("a")), Audience.FOLLOWERS,
            allowComments = false, allowDownloads = true, location = "Diani Beach",
        )
        assertEquals(expected, shared)
    }

    private fun person(name: String) = User(name, name, name, null, false)

    @Test fun `tags point at their photos, and each person is tagged once`() {
        model.addPhotos(listOf("a", "b"))
        model.tag(TaggedPerson(person("ben"), "a", 0.1f, 0.2f))
        model.tag(TaggedPerson(person("cleo")))
        model.tag(TaggedPerson(person("ben"), "b", 0.5f, 0.6f))
        model.share()
        assertEquals(listOf(CreationTag(person("cleo")), CreationTag(person("ben"), "b", 0.5f, 0.6f)), shared.tags)
    }

    @Test fun `people tagged on a photo go with it, and the limit holds`() {
        model.addPhotos(listOf("a"))
        model.tag(TaggedPerson(person("ben"), "a", 0.1f, 0.2f))
        model.tag(TaggedPerson(person("cleo")))
        model.removePhoto("a")
        assertEquals(listOf("cleo"), model.state.value.tags.map { it.user.username })
        model.untag("cleo")
        repeat(25) { model.tag(TaggedPerson(person("p$it"))) }
        assertEquals(CreateViewModel.MAX_TAGS, model.state.value.tags.size)
    }

    @Test fun `a draft opens as it was, and only changes make leaving ask`() {
        val draft = Creation(
            CreationKind.POST, "d", "Hi", listOf(CreationMedia("a", altText = "A cat", mediaId = "m")), Audience.FOLLOWERS,
            location = "Diani", tags = listOf(CreationTag(person("ben"), "a", 0.1f, 0.2f)), savedAt = Instant.ofEpochMilli(9),
        )
        val outbox = FakeOutbox(draft)
        val model = create(outbox, "d")
        assertTrue(model.isDraft)
        assertFalse(model.state.value.hasChanges)
        model.onCaption("Hi!")
        assertTrue(model.state.value.hasChanges)
        model.saveDraft()
        assertEquals(draft.copy(caption = "Hi!", savedAt = Instant.EPOCH), outbox.saved.last())
        assertEquals(Keeping.DONE, model.state.value.keeping)
    }

    @Test fun `a full phone says so and keeps the form`() {
        outbox.answer = Kept.NoRoom
        model.addPhotos(listOf("a"))
        model.saveDraft()
        assertEquals(KeepProblem.NO_ROOM, model.state.value.problem)
        assertEquals(Keeping.NO, model.state.value.keeping)
        outbox.answer = Kept.Done
        model.share()
        assertNull(model.state.value.problem)
        assertEquals(listOf("a"), shared.media.map { it.uri })
    }

    @Test fun `AURI describes a photo it has uploaded, once`() {
        model.addPhotos(listOf("a"))
        model.describe("a")
        val photo = model.state.value.photos.single()
        assertEquals("A cat on a red sofa", photo.altText)
        assertTrue(photo.byAuri)
        assertNull(model.state.value.describing)
        assertEquals(listOf("id-a"), tools.asked)

        // Checked and corrected before posting: the upload goes along, so it isn't repeated.
        model.onAltText("a", "A cat on a sofa")
        assertFalse(model.state.value.photos.single().byAuri)
        model.share()
        assertEquals(listOf("a:"), posts.uploads)
        assertEquals(listOf(CreationMedia("a", altText = "A cat on a sofa", mediaId = "id-a")), shared.media)
    }

    @Test fun `AURI failing leaves the description to write by hand`() {
        tools.result = Outcome.Failure(AppError.Offline)
        model.addPhotos(listOf("a"))
        model.describe("a")
        assertEquals(AppError.Offline, model.state.value.error)
        assertEquals("", model.state.value.photos.single().altText)
        assertTrue(model.state.value.canShare)
    }

    @Test fun `hashtags go on their own line`() {
        assertEquals("Sunday vibes\n\n#cats #home", withTags("Sunday vibes ", listOf("cats", "home")))
        assertEquals("Sunday vibes", withTags("Sunday vibes", emptyList()))
    }

    @Test fun `an unreadable photo stops the post until it's removed`() {
        outbox.answer = Kept.Unreadable("broken")
        model.addPhotos(listOf("broken", "a"))
        model.share()
        assertEquals(KeepProblem.UNREADABLE, model.state.value.problem)
        model.removePhoto("broken")
        assertNull(model.state.value.problem)
        outbox.answer = Kept.Done
        model.share()
        assertEquals(listOf("a"), shared.media.map { it.uri })
    }
}
