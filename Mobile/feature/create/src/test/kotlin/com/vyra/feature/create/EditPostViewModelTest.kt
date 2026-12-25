package com.vyra.feature.create

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.Media
import com.vyra.core.data.NewTag
import com.vyra.core.data.PendingTag
import com.vyra.core.data.Post
import com.vyra.core.data.PostChanges
import com.vyra.core.data.PostTag
import com.vyra.core.data.TagRepository
import com.vyra.core.data.User
import com.vyra.core.data.VideoStatus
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
import java.time.Instant

private fun user(name: String) = User(name, name, name, null, false)

private val photo = Media("m1", "https://x/1.jpg", false, null, VideoStatus.READY, "", "", 1f)

private fun post(media: List<Media>) = Post(
    id = "p", author = user("me"), caption = "Hello", mentions = emptyList(), media = media, original = null,
    commentsEnabled = true, location = "Diani", likeCount = 0, likedBy = emptyList(), commentCount = 0, isLiked = false,
    isSaved = false, followsAuthor = false, isOwn = true, isEdited = false, createdAt = Instant.EPOCH, audience = Audience.FOLLOWERS,
)

@OptIn(ExperimentalCoroutinesApi::class)
class EditPostViewModelTest {
    private val posts = FakePosts().apply { stored = post(listOf(photo)) }
    private var tagged: Outcome<List<PostTag>> = Outcome.Success(
        listOf(PostTag(user("ben"), "m1", 0.1f, 0.2f), PostTag(user("cleo"), null, null, null, isPending = true)),
    )
    private val tags = object : TagRepository {
        override fun pending() = flowOf(PagingData.empty<PendingTag>())
        override suspend fun tagsOf(postId: String) = tagged
        override suspend fun suggest(query: String) = Outcome.Success(emptyList<User>())
        override suspend fun approve(postId: String) = Outcome.Success(Unit)
        override suspend fun remove(postId: String) = Outcome.Success(Unit)
    }
    private val tools = FakeTools()
    private val model by lazy { EditPostViewModel("p", posts, tags, tools, encoder) }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `only what changed is sent`() {
        assertFalse(model.state.value.canSave)
        model.onCaption("Hello ")
        assertNull(model.state.value.changes)
        model.onCaption("Hello there")
        model.onAudience(Audience.PUBLIC)
        model.onLocation("")
        model.save()
        assertEquals(PostChanges(caption = "Hello there", audience = Audience.PUBLIC, location = ""), posts.edited)
        assertTrue(model.state.value.done)
    }

    @Test fun `people who haven't approved yet stay tagged when others change`() {
        model.tag(TaggedPerson(user("dan"), photo.imageUrl, 0.5f, 0.5f))
        model.untag("ben")
        model.save()
        assertEquals(PostChanges(tags = listOf(NewTag("cleo"), NewTag("dan", "m1", 0.5f, 0.5f))), posts.edited)
    }

    @Test fun `a post can't be left empty`() {
        model.onCaption(" ")
        assertTrue(model.state.value.canSave)

        posts.stored = post(emptyList())
        val words = EditPostViewModel("p", posts, tags, tools, encoder)
        words.onCaption(" ")
        assertFalse(words.state.value.canSave)
    }

    @Test fun `without the tags nothing can be edited, as saving would lose them`() {
        tagged = Outcome.Failure(AppError.Offline)
        assertNull(model.state.value.form)
        assertEquals(AppError.Offline, model.state.value.error)
        tagged = Outcome.Success(emptyList())
        model.load()
        assertEquals("Hello", model.state.value.form?.caption)
    }

    @Test fun `a refused change keeps the form`() {
        posts.editResult = Outcome.Failure(AppError.Offline)
        model.onCaption("New")
        model.save()
        assertEquals("New", model.state.value.form?.caption)
        assertEquals(AppError.Offline, model.state.value.error)
        assertTrue(model.state.value.canSave)
    }

    @Test fun `new descriptions alone are saved without editing the post, then it loads again`() {
        model.onAltText("m1", " ")
        assertFalse(model.state.value.hasChanges)
        model.onAltText("m1", "A beach ")
        val loads = posts.refreshed
        model.save()
        assertEquals(listOf("m1:A beach"), posts.described)
        assertNull(posts.edited)
        assertEquals(loads + 1, posts.refreshed)
        assertTrue(model.state.value.done)
    }

    @Test fun `a description that failed is tried again, without sending the saved ones twice`() {
        posts.stored = post(listOf(photo, photo.copy(id = "m2", imageUrl = "https://x/2.jpg")))
        posts.refuses = "m2"
        model.onAltText("m1", "One")
        model.onAltText("m2", "Two")
        model.onCaption("New")
        model.save()
        assertEquals(AppError.Offline, model.state.value.error)
        assertNull(posts.edited)
        posts.refuses = null
        model.save()
        assertEquals(listOf("m1:One", "m2:Two"), posts.described)
        assertEquals(PostChanges(caption = "New"), posts.edited)
        assertTrue(model.state.value.done)
    }

    @Test fun `AURI's description is a suggestion until it's saved`() {
        model.describe("m1")
        assertEquals("A cat on a red sofa", model.state.value.form?.altTexts?.get("m1"))
        assertTrue("m1" in model.state.value.byAuri)
        assertTrue(posts.described.isEmpty())
        model.onAltText("m1", "A cat")
        assertFalse("m1" in model.state.value.byAuri)

        tools.result = Outcome.Failure(AppError.Offline)
        model.describe("m1")
        assertEquals("A cat", model.state.value.form?.altTexts?.get("m1"))
        assertEquals(AppError.Offline, model.state.value.error)
        assertTrue(model.state.value.canSave)
    }

    private val second = photo.copy(id = "m2", imageUrl = "https://x/2.jpg")

    @Test fun `new photos are uploaded with their descriptions, then the post gets its new order`() {
        posts.stored = post(listOf(photo, second))
        model.addPhotos(listOf("new", "new"))
        model.onAltText("new", " A boat ")
        model.moveMedia("new", 0)
        model.tag(TaggedPerson(user("dan"), "new", 0.5f, 0.5f))
        model.removeMedia("m2")
        assertTrue(model.state.value.removesMedia)
        model.save()
        assertEquals(listOf("new:A boat"), posts.uploads)
        assertTrue(posts.described.isEmpty())
        assertEquals(listOf("id-new", "m1"), posts.edited?.mediaIds)
        assertTrue(NewTag("dan", "id-new", 0.5f, 0.5f) in posts.edited?.tags.orEmpty())
        assertTrue(model.state.value.done)
    }

    @Test fun `people tagged on a photo go with it, others stay`() {
        posts.stored = post(listOf(photo, second))
        model.removeMedia("m1")
        model.save()
        assertEquals(PostChanges(mediaIds = listOf("m2"), tags = listOf(NewTag("cleo"))), posts.edited)
    }

    @Test fun `putting the photos back as they were is no change`() {
        posts.stored = post(listOf(photo, second))
        model.moveMedia("m2", 0)
        assertTrue(model.state.value.canSave)
        model.moveMedia("m2", 1)
        model.addPhotos(listOf("new"))
        model.removeMedia("new")
        assertFalse(model.state.value.hasChanges)
    }

    @Test fun `a failed save doesn't upload the same photo again`() {
        model.addPhotos(listOf("one", "two"))
        posts.failUpload = "two"
        model.save()
        assertNull(posts.edited)
        assertEquals(AppError.Offline, model.state.value.error)
        posts.failUpload = null
        model.save()
        assertEquals(listOf("one:", "two:"), posts.uploads)
        assertEquals(listOf("m1", "id-one", "id-two"), posts.edited?.mediaIds)
    }

    @Test fun `a photo that can't be opened stops the save`() {
        model.addPhotos(listOf("broken"))
        model.save()
        assertTrue(model.state.value.unreadable)
        assertNull(posts.edited)
        model.removeMedia("broken")
        assertFalse(model.state.value.unreadable)
    }

    @Test fun `AURI sees a new photo after it's uploaded, and its description is saved with the rest`() {
        model.addPhotos(listOf("new"))
        model.describe("new")
        assertEquals(listOf("id-new"), tools.asked)
        model.save()
        assertEquals(listOf("id-new:A cat on a red sofa"), posts.described)
        assertEquals(listOf("new:"), posts.uploads)
    }

    @Test fun `a reel keeps its video, and a post its last photo unless it has words`() {
        posts.stored = post(listOf(photo.copy(isVideo = true))).copy(isReel = true)
        model.removeMedia("m1")
        model.addPhotos(listOf("new"))
        assertEquals(listOf("m1"), model.state.value.form?.media?.map { it.key })

        posts.stored = post(listOf(photo))
        val other = EditPostViewModel("p", posts, tags, tools, encoder)
        other.removeMedia("m1")
        assertTrue(other.state.value.canSave)
        other.onCaption("")
        assertFalse(other.state.value.canSave)
    }
}
