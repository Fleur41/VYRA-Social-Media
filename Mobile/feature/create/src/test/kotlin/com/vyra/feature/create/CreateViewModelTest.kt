package com.vyra.feature.create

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Audience
import com.vyra.core.data.LocalVideo
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.Post
import com.vyra.core.data.PostRepository
import com.vyra.core.data.ReelOptions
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

    override suspend fun create(
        caption: String,
        mediaIds: List<String>,
        audience: Audience,
        commentsEnabled: Boolean,
    ): Outcome<Unit> {
        created = mediaIds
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

    override fun reelViewed(id: String) = Unit
    override fun reels(): Flow<PagingData<Post>> = flowOf()
    override fun home(): Flow<PagingData<Post>> = flowOf()
    override fun postsOf(username: String): Flow<PagingData<Post>> = flowOf()
    override fun post(id: String): Flow<Post?> = flowOf(null)
    override suspend fun refresh(id: String) = Outcome.Success(Unit)
    override suspend fun setLiked(id: String, liked: Boolean) = Outcome.Success(Unit)
    override suspend fun setSaved(id: String, saved: Boolean) = Outcome.Success(Unit)
    override suspend fun hide(id: String) = Outcome.Success(Unit)
    override suspend fun delete(id: String) = Outcome.Success(Unit)
}

private val encoder = object : PhotoEncoder {
    override suspend fun encode(uri: String, maxSide: Int) = if (uri == "broken") null else uri.encodeToByteArray()
}

@OptIn(ExperimentalCoroutinesApi::class)
class CreateViewModelTest {
    private val posts = FakePosts()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val model by lazy { CreateViewModel(posts, encoder) }

    @Test fun `an empty post can't be shared`() {
        model.onCaption("   ")
        model.share()
        assertNull(posts.created)
    }

    @Test fun `photos keep their order and stop at ten`() {
        model.addPhotos((1..12).map { "p$it" })
        model.share()
        assertEquals((1..10).map { "id-p$it" }, posts.created)
        assertTrue(model.state.value.shared)
    }

    @Test fun `trying again only uploads what's missing`() {
        model.addPhotos(listOf("a", "b"))
        posts.failUpload = "b"
        model.share()
        assertEquals(AppError.Offline, model.state.value.error)
        assertFalse(model.state.value.sharing)
        assertNull(posts.created)
        posts.failUpload = null
        model.share()
        assertEquals(listOf("a:", "b:"), posts.uploads)
        assertEquals(listOf("id-a", "id-b"), posts.created)
    }

    @Test fun `a new description uploads the photo again`() {
        model.addPhotos(listOf("a", "b"))
        posts.failUpload = "b"
        model.share()
        posts.failUpload = null
        model.onAltText("a", "A cat")
        model.share()
        assertEquals(listOf("a:", "a:A cat", "b:"), posts.uploads)
    }

    @Test fun `an unreadable photo stops the post until it's removed`() {
        model.addPhotos(listOf("broken", "a"))
        model.share()
        assertTrue(model.state.value.unreadablePhoto)
        assertNull(posts.created)
        model.removePhoto("broken")
        model.share()
        assertEquals(listOf("id-a"), posts.created)
    }
}
