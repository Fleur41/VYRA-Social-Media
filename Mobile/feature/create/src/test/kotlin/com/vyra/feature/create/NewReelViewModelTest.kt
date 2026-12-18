package com.vyra.feature.create

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.Post
import com.vyra.core.data.NewTag
import com.vyra.core.data.ReelOptions
import com.vyra.core.data.Sound
import com.vyra.core.data.SoundRepository
import com.vyra.core.data.User
import com.vyra.core.data.VideoProblem
import com.vyra.core.data.VideoReader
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

/** Videos named after their length in seconds. */
private val videos = object : VideoReader {
    override fun isVideo(uri: String) = true
    override suspend fun read(uri: String) =
        uri.toDoubleOrNull()?.let { seconds -> LocalVideo("video/mp4", 1, seconds) { error("unused") } }
}

private val trumpet = Sound("s1", "Original audio – ben", User("u1", "ben", "Ben", null, false), "r1", true, false, 3)

private class FakeSounds : SoundRepository {
    var result: Outcome<Sound> = Outcome.Success(trumpet)
    override suspend fun sound(id: String) = result
    override fun reels(id: String): Flow<PagingData<Post>> = flowOf()
    override suspend fun change(id: String, allowReuse: Boolean?, allowDownload: Boolean?) = result
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewReelViewModelTest {
    private val posts = FakePosts()
    private val sounds = FakeSounds()
    private val model by lazy { NewReelViewModel(NewReelRoute(), posts, videos, sounds) }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a video that's too long or broken is never uploaded`() {
        model.onPicked("181")
        assertEquals(VideoProblem.TOO_LONG, model.state.value.problem)
        model.share()
        model.onPicked("broken")
        assertEquals(VideoProblem.UNREADABLE, model.state.value.problem)
        model.share()
        assertTrue(posts.uploads.isEmpty())
        model.onPicked("180")
        model.share()
        assertEquals(listOf("id-video"), posts.created)
        assertTrue(model.state.value.shared)
    }

    @Test fun `trying again doesn't upload the video twice, unless it's another one`() {
        posts.reelResult = Outcome.Failure(AppError.Offline)
        model.onPicked("10")
        model.share()
        assertEquals(AppError.Offline, model.state.value.error)
        assertFalse(model.state.value.sharing)
        assertNull(posts.created)
        model.share()
        assertEquals(1, posts.uploads.size)
        model.onPicked("11")
        posts.reelResult = Outcome.Success(Unit)
        model.share()
        assertEquals(2, posts.uploads.size)
        assertTrue(model.state.value.shared)
    }

    @Test fun `new reels can be downloadable and keep their sound to themselves`() {
        model.onPicked("10")
        model.onAllowDownloads(true)
        model.onAllowSoundReuse(false)
        model.share()
        assertEquals(ReelOptions(Audience.PUBLIC, commentsEnabled = true, allowDownloads = true, soundId = null, allowSoundReuse = false), posts.reelOptions)
    }

    @Test fun `people tagged in a reel are sent with it, each once`() {
        val ben = User("2", "ben", "Ben", null, false)
        model.onPicked("10")
        model.tag(TaggedPerson(ben))
        model.tag(TaggedPerson(ben))
        model.tag(TaggedPerson(User("3", "cleo", "Cleo", null, false)))
        model.untag("3")
        model.share()
        assertEquals(listOf(NewTag("ben")), posts.reelOptions?.tags)
    }

    @Test fun `a reel made with a sound sends it, and can go back to its own`() {
        val withSound = NewReelViewModel(NewReelRoute(soundId = "s1"), posts, videos, sounds)
        assertEquals(trumpet, withSound.state.value.sound)
        withSound.onPicked("10")
        withSound.share()
        assertEquals("s1", posts.reelOptions?.soundId)

        val without = NewReelViewModel(NewReelRoute(soundId = "s1"), FakePosts(), videos, sounds)
        without.removeSound()
        assertFalse(without.state.value.usesSound)
    }

    @Test fun `a sound that can't be loaded holds the reel back until it loads or is removed`() {
        sounds.result = Outcome.Failure(AppError.Offline)
        val model = NewReelViewModel(NewReelRoute(soundId = "s1"), posts, videos, sounds)
        model.onPicked("10")
        assertEquals(AppError.Offline, model.state.value.soundError)
        assertFalse(model.state.value.canShare)
        sounds.result = Outcome.Success(trumpet)
        model.loadSound()
        assertTrue(model.state.value.canShare)
        sounds.result = Outcome.Failure(AppError.Offline)
        val other = NewReelViewModel(NewReelRoute(soundId = "s1"), posts, videos, sounds)
        other.onPicked("10")
        other.removeSound()
        assertTrue(other.state.value.canShare)
    }
}
