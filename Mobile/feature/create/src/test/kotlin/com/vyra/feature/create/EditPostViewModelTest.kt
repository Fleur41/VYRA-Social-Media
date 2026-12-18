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
    private val model by lazy { EditPostViewModel("p", posts, tags, tools) }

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
        val words = EditPostViewModel("p", posts, tags, tools)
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
}
