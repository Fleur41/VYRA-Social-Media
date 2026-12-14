package com.vyra.feature.stories

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.Highlight
import com.vyra.core.data.HighlightStories
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.Story
import com.vyra.core.data.StoryDetails
import com.vyra.core.data.StoryPerson
import com.vyra.core.data.StoryRepository
import com.vyra.core.data.StoryRing
import com.vyra.core.data.StoryViewer
import com.vyra.core.data.User
import com.vyra.core.data.VideoStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

private fun user(name: String) = User(name, name, "", null, false)

private fun story(id: String, seen: Boolean = false, own: Boolean = false) = Story(
    id = id, author = user("x"), mediaUrl = "u", isVideo = false, videoStatus = VideoStatus.READY, caption = "",
    altText = "", forCloseFriends = false, allowReactions = true, allowReplies = true, createdAt = Instant.EPOCH, isSeen = seen,
    reaction = null, isOwn = own, viewCount = 0,
)

private class FakeStories(names: List<String>) : StoryRepository {
    override val people = MutableStateFlow(names.map { StoryPerson(user(it), true) })
    var byPerson = mapOf(
        "ben" to listOf(story("b1", seen = true), story("b2"), story("b3")),
        "gone" to emptyList(),
        "cleo" to listOf(story("c1")),
    )
    var result: Outcome<Unit> = Outcome.Success(Unit)
    val seen = mutableListOf<String>()
    val reactions = mutableListOf<String?>()
    val replies = mutableListOf<String>()
    var offline = false

    override suspend fun stories(username: String): Outcome<List<Story>> =
        if (offline) Outcome.Failure(AppError.Offline) else Outcome.Success(byPerson.getValue(username))
    override suspend fun markSeen(story: Story) = result.also { seen += story.id }
    override suspend fun react(id: String, emoji: String?) = result.also { reactions += emoji }
    override suspend fun reply(id: String, text: String, clientId: String) = result.also { replies += clientId }
    override suspend fun delete(id: String) = result
    override suspend fun refreshPeople() = result
    override fun viewers(id: String): Flow<PagingData<StoryViewer>> = flowOf()
    override suspend fun sharePhoto(jpeg: ByteArray, details: StoryDetails) = result
    override suspend fun shareVideo(video: LocalVideo, details: StoryDetails, onProgress: (Float) -> Unit) = result
    override fun clear() = Unit

    val highlightCalls = mutableListOf<String>()
    var highlight = HighlightStories("h1", "Trip", listOf(story("old1", own = true), story("old2", own = true)))
    var archiveOn = false
    override suspend fun ring(username: String) = Outcome.Success(StoryRing.NONE)
    override val highlightChanges = MutableStateFlow(0)
    override suspend fun highlights(username: String) = Outcome.Success(listOf(Highlight("h1", "Trip", null, 2)))
    override suspend fun highlight(id: String) = if (offline) Outcome.Failure(AppError.Offline) else Outcome.Success(highlight)
    override suspend fun createHighlight(title: String, storyIds: List<String>) =
        Outcome.Success("new").also { highlightCalls += "create $title $storyIds" }
    override suspend fun changeHighlight(id: String, title: String, storyIds: List<String>) =
        result.also { highlightCalls += "change $id $title $storyIds" }
    override suspend fun deleteHighlight(id: String) = result.also { highlightCalls += "delete $id" }
    override suspend fun addToHighlight(id: String, storyId: String) = result.also { highlightCalls += "add $id $storyId" }
    override suspend fun removeFromHighlight(id: String, storyId: String) = result.also { highlightCalls += "remove $id $storyId" }
    override fun archive(): Flow<PagingData<Story>> = flowOf(PagingData.empty())
    override suspend fun isArchiveOn() = Outcome.Success(archiveOn)
    override suspend fun setArchive(on: Boolean) = result.also { if (it is Outcome.Success) archiveOn = on }
}

private fun account(name: String) = Account(name, name, "", true, "", null, false, "", "", "", false, 0, 0, 0)

private class FakeAccounts : AccountRepository by stubAccounts() {
    override val account = MutableStateFlow<Account?>(account("ben"))
}

private fun stubAccounts(): AccountRepository = java.lang.reflect.Proxy.newProxyInstance(
    AccountRepository::class.java.classLoader,
    arrayOf(AccountRepository::class.java),
) { _, method, _ -> error(method.name) } as AccountRepository

@OptIn(ExperimentalCoroutinesApi::class)
class StoriesViewModelTest {
    private val stories = FakeStories(listOf("ben", "gone", "cleo"))

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun open(username: String) = StoriesViewModel(StoriesRoute(username), stories)
    private val StoriesViewModel.current get() = state.value.story?.id

    @Test fun `starts at the first unseen story and goes on to the next person, past empty ones`() {
        val model = open("ben")
        assertEquals("b2", model.current)
        model.next()
        assertEquals("b3", model.current)
        model.next()
        assertEquals("c1", model.current)
        model.next()
        assertTrue(model.state.value.finished)
    }

    @Test fun `goes back past empty people, and starts the very first story again`() {
        val model = open("cleo")
        model.previous()
        assertEquals("b2", model.current)
        model.previous()
        model.previous()
        assertEquals("b1", model.current)
        assertEquals(1, model.state.value.restarts)
        assertFalse(model.state.value.finished)
    }

    @Test fun `someone who isn't on Home is shown alone`() {
        stories.byPerson += "dan" to listOf(story("d1"))
        val model = open("dan")
        assertEquals("d1", model.current)
        model.next()
        assertTrue(model.state.value.finished)
    }

    @Test fun `offline can be tried again`() {
        stories.offline = true
        val model = open("ben")
        assertEquals(AppError.Offline, model.state.value.loadError)
        stories.offline = false
        model.retry()
        assertEquals("b2", model.current)
    }

    @Test fun `a story counts as seen once, and never your own`() {
        val model = open("ben")
        repeat(2) { model.shown(story("b2")) }
        model.shown(story("mine", own = true))
        assertEquals(listOf("b2"), stories.seen)
    }

    @Test fun `the same reaction again takes it back, and a failed one too`() {
        val model = open("ben")
        model.react(model.state.value.story!!, "A")
        assertEquals("A", model.state.value.story!!.reaction)
        model.react(model.state.value.story!!, "A")
        assertNull(model.state.value.story!!.reaction)
        assertEquals(listOf("A", null), stories.reactions)
        stories.result = Outcome.Failure(AppError.Offline)
        model.react(model.state.value.story!!, "B")
        assertNull(model.state.value.story!!.reaction)
        assertEquals(AppError.Offline, model.state.value.actionError)
    }

    @Test fun `deleting the last of your stories moves on`() {
        val model = open("cleo")
        model.delete(model.state.value.story!!)
        assertTrue(model.state.value.finished)
    }

    @Test fun `a reply that fails can be sent again with the same id`() {
        val model = open("ben")
        val story = model.state.value.story!!
        stories.result = Outcome.Failure(AppError.Offline)
        model.reply(story, "Nice!", "id-1")
        assertEquals(AppError.Offline, model.state.value.actionError)
        assertEquals(0, model.state.value.replies)
        stories.result = Outcome.Success(Unit)
        model.reply(story, "Nice!", "id-1")
        assertEquals(1, model.state.value.replies)
        assertEquals(listOf("id-1", "id-1"), stories.replies)
        assertEquals(story.id, model.current)
    }

    @Test fun `from a profile only that person's stories play`() {
        val model = StoriesViewModel(StoriesRoute("ben", alone = true), stories)
        model.next()
        model.next()
        assertTrue(model.state.value.finished)
    }

    @Test fun `a highlight plays from its start, isn't marked seen, and your own can lose a story`() {
        val model = StoriesViewModel(StoriesRoute("ben", highlightId = "h1"), stories)
        assertEquals("old1", model.current)
        model.shown(model.state.value.story!!)
        assertEquals(emptyList<String>(), stories.seen)
        model.removeFromHighlight(model.state.value.story!!)
        assertEquals("old2", model.current)
        model.removeFromHighlight(model.state.value.story!!)
        assertTrue(model.state.value.finished)
        assertEquals(listOf("remove h1 old1", "remove h1 old2"), stories.highlightCalls)
    }

    @Test fun `adding a story to a highlight says where it went`() {
        val model = open("ben")
        model.loadMyHighlights()
        val trip = model.state.value.myHighlights!!.single()
        model.addToHighlight(model.state.value.story!!, trip)
        assertEquals("Trip", model.state.value.addedTo)
        assertEquals(listOf("add h1 b2"), stories.highlightCalls)
    }

    @Test fun `a new highlight starts with the chosen story and keeps the order stories are picked in`() {
        val editor = HighlightEditorViewModel(HighlightEditorRoute(storyId = "b3"), stories, FakeAccounts())
        assertEquals(listOf("b3"), editor.state.value.chosen)
        assertEquals(listOf("b3", "b2", "b1"), editor.state.value.current.map { it.id })
        editor.save()
        assertEquals(emptyList<String>(), stories.highlightCalls)
        editor.onTitle("Weekend")
        editor.toggle(story("b1"))
        editor.toggle(story("b3"))
        editor.toggle(story("b3"))
        editor.save()
        assertEquals(listOf("create Weekend [b1, b3]"), stories.highlightCalls)
        assertTrue(editor.state.value.done)
    }

    @Test fun `editing loads the highlight, and a failed save stays on screen`() {
        val editor = HighlightEditorViewModel(HighlightEditorRoute(id = "h1"), stories, FakeAccounts())
        assertEquals("Trip", editor.state.value.title)
        assertEquals(listOf("old1", "old2"), editor.state.value.chosen)
        stories.result = Outcome.Failure(AppError.Offline)
        editor.save()
        assertEquals(AppError.Offline, editor.state.value.error)
        assertFalse(editor.state.value.done)
        editor.setArchive(true)
        assertEquals(false, editor.state.value.archiveOn)
        stories.result = Outcome.Success(Unit)
        editor.setArchive(true)
        assertEquals(true, editor.state.value.archiveOn)
        editor.delete()
        assertTrue(editor.state.value.done)
    }
}
