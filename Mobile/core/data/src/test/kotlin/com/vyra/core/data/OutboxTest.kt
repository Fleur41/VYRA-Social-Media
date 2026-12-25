package com.vyra.core.data

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy

/** Fails on whatever a test doesn't expect to be called. */
private inline fun <reified T> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} is unused") } as T

private class FakePosts : PostRepository by unused() {
    val uploads = mutableListOf<String>()
    val described = mutableListOf<String>()
    val created = mutableListOf<Pair<List<String>, PostOptions>>()
    val reels = mutableListOf<Pair<String, ReelOptions>>()
    var upload: suspend (String) -> Outcome<String> = { Outcome.Success("id-$it") }
    var create: suspend () -> Outcome<Unit> = { Outcome.Success(Unit) }

    override suspend fun uploadPhoto(jpeg: ByteArray, altText: String): Outcome<String> {
        val name = jpeg.decodeToString()
        return upload(name).also { if (it is Outcome.Success) uploads += name }
    }

    override suspend fun describe(mediaId: String, altText: String): Outcome<Unit> {
        described += "$mediaId:$altText"
        return Outcome.Success(Unit)
    }

    override suspend fun create(caption: String, mediaIds: List<String>, options: PostOptions) =
        create.invoke().also { if (it is Outcome.Success) created += mediaIds to options }

    override suspend fun uploadVideo(video: LocalVideo, onProgress: (Float) -> Unit): Outcome<String> {
        onProgress(0.5f)
        uploads += "video"
        return Outcome.Success("id-video")
    }

    override suspend fun createReel(caption: String, mediaId: String, options: ReelOptions) =
        create.invoke().also { if (it is Outcome.Success) reels += mediaId to options }
}

private class FakeStories : StoryRepository by unused() {
    val shared = mutableListOf<StoryDetails>()
    override suspend fun sharePhoto(jpeg: ByteArray, details: StoryDetails): Outcome<Unit> {
        shared += details
        return Outcome.Success(Unit)
    }

    override suspend fun shareVideo(video: LocalVideo, details: StoryDetails, onProgress: (Float) -> Unit) =
        sharePhoto(byteArrayOf(), details)
}

private class FakeScheduler : UploadScheduler {
    val scheduled = mutableListOf<String>()
    val running = mutableMapOf<String, Job>()
    override fun schedule(id: String) {
        scheduled += id
    }

    override fun cancel(id: String) {
        running[id]?.cancel()
    }

    override fun cancelAll() = running.values.forEach { it.cancel() }
}

/** Files are written on other threads, so these run in real time. */
class OutboxTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root by lazy { File(temporary.root, "creations") }
    private val posts = FakePosts()
    private val stories = FakeStories()
    private val scheduler = FakeScheduler()

    private fun test(body: suspend Scope.() -> Unit) = runBlocking {
        val background = Job()
        Scope(DefaultOutbox(testStore(root), posts, stories, testVideos, scheduler, this + background), this).body()
        background.cancel()
    }

    private operator fun CoroutineScope.plus(job: Job) =
        CoroutineScope(coroutineContext + job)

    private inner class Scope(val outbox: Outbox, private val scope: CoroutineScope) {
        suspend fun upload() = outbox.uploads.first().singleOrNull()
        suspend fun drafts() = outbox.drafts.first()
        fun work(id: String) = scope.launch { outbox.send(id) }.also { scheduler.running[id] = it }
        fun restarted() = Scope(DefaultOutbox(testStore(root), posts, stories, testVideos, scheduler, scope), scope)
    }

    private val post = Creation(CreationKind.POST, id = "p", caption = "Hi", media = listOf(CreationMedia("a"), CreationMedia("b")))

    @Test fun `a shared post is kept, sent once with its id, and cleaned up`() = test {
        val ben = User("2", "ben", "Ben", null, false)
        val tagged = post.copy(tags = listOf(CreationTag(ben, "b", 0.1f, 0.2f)), location = "Diani", audience = Audience.FOLLOWERS)
        assertEquals(Kept.Done, outbox.share(tagged))
        assertEquals(listOf("p"), scheduler.scheduled)
        assertEquals(UploadStatus.WAITING, upload()?.status)
        assertTrue(outbox.send("p"))
        val (ids, options) = posts.created.single()
        assertEquals(listOf("id-a", "id-b"), ids)
        assertEquals("p", options.clientId)
        assertEquals("Diani", options.location)
        assertEquals(Audience.FOLLOWERS, options.audience)
        assertEquals(listOf(NewTag("ben", "id-b", 0.1f, 0.2f)), options.tags)
        assertNull(upload())
        assertTrue(root.listFiles().orEmpty().isEmpty())
        // WorkManager starting it once more does nothing.
        assertTrue(outbox.send("p"))
        assertEquals(1, posts.created.size)
    }

    @Test fun `without a connection it waits, and only what's missing is uploaded later, also after a restart`() = test {
        outbox.share(post)
        posts.upload = { if (it == "b") Outcome.Failure(AppError.Offline) else Outcome.Success("id-$it") }
        assertFalse(outbox.send("p", lastTry = true))
        assertEquals(UploadStatus.WAITING, upload()?.status)
        assertEquals(AppError.Offline, upload()?.error)

        posts.upload = { Outcome.Success("id-$it") }
        val later = restarted()
        later.outbox.resume()
        assertEquals(listOf("p", "p"), scheduler.scheduled)
        assertTrue(later.outbox.send("p"))
        assertEquals(listOf("a", "b"), posts.uploads)
        assertEquals(listOf("id-a", "id-b"), posts.created.single().first)
    }

    @Test fun `a server in trouble is tried again until the last try`() = test {
        posts.create = { Outcome.Failure(AppError.Api(503, "down", "Down")) }
        outbox.share(post)
        assertFalse(outbox.send("p"))
        assertEquals(UploadStatus.WAITING, upload()?.status)
        assertTrue(outbox.send("p", lastTry = true))
        assertEquals(UploadStatus.FAILED, upload()?.status)
    }

    @Test fun `a refused post says why, and can be tried again or finished as a draft`() = test {
        val refusal = AppError.Api(400, "invalid", "No")
        posts.create = { Outcome.Failure(refusal) }
        outbox.share(post)
        assertTrue(outbox.send("p"))
        assertEquals(UploadStatus.FAILED, upload()?.status)
        assertEquals(refusal, upload()?.error)

        outbox.retry("p")
        assertEquals(listOf("p", "p"), scheduler.scheduled)
        assertEquals(UploadStatus.WAITING, upload()?.status)
        assertTrue(outbox.send("p"))

        assertTrue(outbox.toDraft("p"))
        assertNull(upload())
        assertEquals(listOf("id-a", "id-b"), outbox.draft("p")?.media?.map { it.mediaId })
        // Changed and shared again, only the new description goes up.
        posts.create = { Outcome.Success(Unit) }
        val draft = outbox.draft("p")!!
        outbox.share(draft.copy(media = listOf(draft.media[0].copy(altText = "A cat"), draft.media[1])))
        assertTrue(outbox.send("p"))
        assertEquals(listOf("a", "b"), posts.uploads)
        assertEquals(listOf("id-a:A cat"), posts.described)
        assertEquals("p", posts.created.single().second.clientId)
    }

    @Test fun `uploads the server has deleted are uploaded again`() = test {
        posts.create = { Outcome.Failure(AppError.Offline) }
        outbox.share(post)
        assertFalse(outbox.send("p"))
        posts.create = {
            if (posts.uploads.size == 2) Outcome.Failure(AppError.Api(400, "invalid", "No", mapOf("media_ids" to "Gone"))) else Outcome.Success(Unit)
        }
        assertTrue(outbox.send("p"))
        assertEquals(listOf("a", "b", "a", "b"), posts.uploads)
        assertEquals(1, posts.created.size)
    }

    @Test fun `stopping an upload halfway keeps it as a draft`() = test {
        val started = CompletableDeferred<Unit>()
        posts.upload = {
            started.complete(Unit)
            CompletableDeferred<Outcome<String>>().await()
        }
        outbox.share(post)
        work("p")
        started.await()
        assertEquals(UploadStatus.SENDING, upload()?.status)
        assertTrue(outbox.toDraft("p"))
        assertNull(upload())
        assertEquals(listOf("p"), drafts().map { it.id })
        assertTrue(posts.created.isEmpty())
    }

    @Test fun `once the server is making the post, it's too late to stop`() = test {
        val finishing = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        posts.create = {
            finishing.complete(Unit)
            answer.await()
            Outcome.Success(Unit)
        }
        outbox.share(post)
        val job = work("p")
        finishing.await()
        assertEquals(UploadStatus.FINISHING, upload()?.status)
        assertFalse(outbox.toDraft("p"))
        outbox.delete("p")
        answer.complete(Unit)
        job.join()
        assertEquals(1, posts.created.size)
        assertTrue(drafts().isEmpty())
    }

    @Test fun `drafts are kept until deleted or shared, last saved first`() = test {
        outbox.saveDraft(post)
        delay(5)
        outbox.saveDraft(post.copy(id = "q"))
        assertEquals(listOf("q", "p"), drafts().map { it.id })
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(listOf("q", "p"), restarted().drafts().map { it.id })
        outbox.delete("q")
        outbox.share(outbox.draft("p")!!)
        assertTrue(drafts().isEmpty())
        assertEquals("p", upload()?.creation?.id)
    }

    @Test fun `reels and stories go with their own choices`() = test {
        val video = listOf(CreationMedia("v", isVideo = true))
        outbox.share(Creation(CreationKind.REEL, id = "r", media = video, soundId = "s1", allowSoundReuse = false))
        assertTrue(outbox.send("r"))
        val (id, options) = posts.reels.single()
        assertEquals("id-video", id)
        assertEquals(ReelOptions(Audience.PUBLIC, true, false, soundId = "s1", allowSoundReuse = false, clientId = "r"), options)

        val photo = listOf(CreationMedia("a", altText = "A cat"))
        outbox.share(Creation(CreationKind.STORY, id = "s", caption = "Hi", media = photo, closeFriendsOnly = true))
        assertTrue(outbox.send("s"))
        assertEquals(StoryDetails("Hi", "A cat", closeFriendsOnly = true, clientId = "s"), stories.shared.single())
    }

    @Test fun `signing out leaves nothing behind`() = test {
        outbox.saveDraft(post)
        outbox.share(post.copy(id = "q"))
        outbox.clear()
        assertTrue(drafts().isEmpty())
        assertNull(upload())
        assertFalse(root.exists())
        assertTrue(outbox.send("q"))
        assertTrue(posts.uploads.isEmpty())
    }
}
