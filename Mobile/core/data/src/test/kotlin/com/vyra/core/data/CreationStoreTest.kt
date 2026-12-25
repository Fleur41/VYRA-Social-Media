package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/** Encodes a photo as its own address; "broken" ones can't be read. */
internal val testPhotos = object : PhotoEncoder {
    override suspend fun encode(uri: String, maxSide: Int) = if (uri.startsWith("broken")) null else uri.encodeToByteArray()
}

internal val testVideos = object : VideoReader {
    override fun isVideo(uri: String) = true
    override suspend fun read(uri: String) =
        if (uri.startsWith("broken")) null else LocalVideo("video/mp4", 5, 1.0) { "movie".byteInputStream() }
}

internal fun testStore(root: File) = CreationStore(root, testPhotos, testVideos, Moshi.Builder().build())

class CreationStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root by lazy { File(temporary.root, "creations") }
    private val store by lazy { testStore(root) }
    private val ben = User("2", "ben", "Ben", null, true)

    private suspend fun keep(creation: Creation, status: UploadStatus? = null): Creation {
        var kept: Creation? = null
        assertEquals(Kept.Done, store.keep(creation, status) { kept = it })
        return kept!!
    }

    private fun CreationMedia.file() = File(uri.removePrefix("file://"))

    @Test fun `everything on the form comes back, with the app's own copies`() = runTest {
        val post = Creation(
            kind = CreationKind.POST,
            caption = "Hello",
            media = listOf(CreationMedia("a", altText = "A cat", byAuri = true), CreationMedia("b", mediaId = "m1", savedAltText = "x")),
            audience = Audience.FOLLOWERS,
            allowComments = false,
            allowDownloads = true,
            location = "Diani",
            tags = listOf(CreationTag(ben, "b", 0.1f, 0.2f), CreationTag(ben)),
            soundId = "s1",
            allowSoundReuse = false,
            closeFriendsOnly = true,
            savedAt = Instant.ofEpochMilli(5_000),
        )
        val kept = keep(post)
        assertEquals(listOf("a", "b"), kept.media.map { it.file().readText() })
        assertEquals(kept.media[1].uri, kept.tags[0].photo)
        assertNull(kept.tags[1].photo)
        assertEquals(post, kept.copy(media = post.media, tags = post.tags))
        assertEquals(listOf(StoredCreation(kept, null)), testStore(root).all())
    }

    @Test fun `saving again keeps the copies still used and deletes the others`() = runTest {
        val first = keep(Creation(CreationKind.POST, media = listOf(CreationMedia("a"), CreationMedia("b"))))
        val second = keep(first.copy(media = listOf(first.media[1], CreationMedia("c"))))
        assertFalse(first.media[0].file().exists())
        assertEquals(first.media[1], second.media[0])
        assertEquals(listOf("b", "c"), second.media.map { it.file().readText() })
    }

    @Test fun `a video is copied whole`() = runTest {
        val video = keep(Creation(CreationKind.REEL, media = listOf(CreationMedia("v", isVideo = true)))).media.single()
        assertEquals("movie", video.file().readText())
        assertTrue(video.uri.endsWith(".mp4"))
    }

    @Test fun `something unreadable is refused and leaves what was saved before`() = runTest {
        val broken = CreationMedia("broken")
        assertEquals(Kept.Unreadable("broken"), store.keep(Creation(CreationKind.POST, media = listOf(CreationMedia("a"), broken)), null) {})
        assertTrue(root.listFiles().orEmpty().isEmpty())

        val draft = keep(Creation(CreationKind.POST, media = listOf(CreationMedia("a"))))
        assertEquals(Kept.Unreadable("broken"), store.keep(draft.copy(media = listOf(broken)), null) {})
        assertEquals(draft, store.all().single().creation)
        assertEquals("a", draft.media.single().file().readText())
    }

    @Test fun `what was being sent waits after a restart, and a refusal keeps its reason`() = runTest {
        val sending = keep(Creation(CreationKind.POST, caption = "1"), UploadStatus.SENDING)
        val failed = keep(Creation(CreationKind.POST, caption = "2"), UploadStatus.FAILED)
        store.write(StoredCreation(failed, UploadStatus.FAILED, AppError.Api(400, "invalid", "No", mapOf("caption" to "Too long"))))
        val all = testStore(root).all().associateBy { it.creation.id }
        assertEquals(UploadStatus.WAITING, all[sending.id]?.status)
        assertEquals(UploadStatus.FAILED, all[failed.id]?.status)
        assertEquals("Too long", (all[failed.id]?.error as AppError.Api).message)
    }

    @Test fun `half-made folders are cleaned up`() = runTest {
        File(root, "x").mkdirs()
        File(root, "x/photo.jpg").writeText("a")
        File(root, "y").mkdirs()
        File(root, "y/creation.json").writeText("{ broken")
        assertTrue(store.all().isEmpty())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }
}
