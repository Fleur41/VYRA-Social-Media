package com.vyra.feature.create

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.VideoProblem
import com.vyra.core.data.VideoReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class NewReelViewModelTest {
    private val posts = FakePosts()
    private val model by lazy { NewReelViewModel(posts, videos) }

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
}
