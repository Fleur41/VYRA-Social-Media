package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.DownloadDto
import com.vyra.core.network.DownloadItemDto
import com.vyra.core.network.InsightsDto
import com.vyra.core.network.PostActionDto
import com.vyra.core.network.PostDto
import com.vyra.core.network.PostToolsApi
import com.vyra.core.network.ShareDto
import com.vyra.core.network.ShareLinkDto
import com.vyra.core.network.SimilarDto
import com.vyra.core.network.SimilarResultDto
import com.vyra.core.network.TranslateDto
import com.vyra.core.network.TranslationDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

private fun post(id: String) = PostDto(
    id = id, author = UserDto("id-ben", "ben", "Ben", null, false), caption = "", mentions = emptyList(),
    media = emptyList(), repostOf = null, commentsEnabled = true, locationName = "", likeCount = 0,
    likedBy = emptyList(), commentCount = 0, viewerHasLiked = false, viewerHasSaved = false, isOwn = false,
    editedAt = null, createdAt = "2026-12-14T09:00:00Z",
)

private class FakeToolsApi : PostToolsApi {
    var actions = listOf<PostActionDto>()
    var refuseDownload = false
    val shares = mutableListOf<ShareDto>()
    val translations = mutableListOf<TranslateDto>()

    override suspend fun actions(id: String) = actions
    override suspend fun download(id: String): DownloadDto {
        if (refuseDownload) {
            val body = """{"error":{"code":"permission_denied","message":"No","details":{"reason":"creator_disabled_downloads"}}}"""
            throw HttpException(Response.error<Any>(403, body.toResponseBody()))
        }
        return DownloadDto(
            listOf(DownloadItemDto("https://x/1", "vyra_ben_1.mp4", "video"), DownloadItemDto("https://x/2", "../../evil name.jpg", "image")),
            600,
            "@ben on VYRA",
        )
    }
    override suspend fun downloadAudio(id: String) = DownloadDto(listOf(DownloadItemDto("https://x/a", "vyra_a.m4a", "audio")))
    override suspend fun share(id: String, body: ShareDto) = ShareLinkDto("vyra://posts/$id").also { shares += body }
    override suspend fun translate(body: TranslateDto) = TranslationDto("t1", "Hello").also { translations += body }
    override suspend fun insights(id: String) = InsightsDto(
        views = 40, likes = 5, comments = 4, reposts = 3, saves = 2, shares = 3,
        sharesByChannel = mapOf("message" to 2, "copy_link" to 1),
        viewsBySource = mapOf("other" to 2, "feed" to 9, "a new place" to 10, "reels" to 0),
        viewsFromFollowers = 7, recentDays = 90,
    )
    override suspend fun similar(id: String) = SimilarDto(listOf(SimilarResultDto(0.9, post("p2")), SimilarResultDto(0.8, post("p3"))))
}

private class FakeDownloader : FileDownloader {
    val started = mutableListOf<Triple<String, String, String>>()
    var works = true
    override fun start(url: String, fileName: String, description: String) =
        works.also { if (it) started += Triple(url, fileName, description) }
}

class PostToolsRepositoryTest {
    private val api = FakeToolsApi()
    private val downloader = FakeDownloader()
    private val tools = DefaultPostToolsRepository(api, ApiCaller(Moshi.Builder().build()), downloader)

    @Test fun `the server's reasons decide what's shown, what's greyed out and what's left out`() = runTest {
        api.actions = listOf(
            PostActionDto("save", true),
            PostActionDto("download_media", false, "creator_disabled_downloads"),
            PostActionDto("download_audio", false, "audio_not_licensed_for_export"),
            PostActionDto("translate_caption", false, "no_caption"),
            PostActionDto("find_similar", false, "media_not_ready"),
        )
        val access = (tools.tools("p1") as Outcome.Success).data
        assertEquals(ToolAccess.TURNED_OFF, access[PostTool.DOWNLOAD_MEDIA])
        assertEquals(ToolAccess.NOT_ORIGINAL, access[PostTool.DOWNLOAD_AUDIO])
        assertEquals(ToolAccess.HIDDEN, access[PostTool.TRANSLATE])
        assertEquals(ToolAccess.NOT_READY, access[PostTool.FIND_SIMILAR])

        api.actions = listOf(PostActionDto("download_media", true), PostActionDto("find_similar", false, "something_new"))
        val later = (tools.tools("p1") as Outcome.Success).data
        assertEquals(ToolAccess.ALLOWED, later[PostTool.DOWNLOAD_MEDIA])
        assertEquals(ToolAccess.HIDDEN, later[PostTool.FIND_SIMILAR])
        assertEquals(ToolAccess.HIDDEN, later[PostTool.DOWNLOAD_AUDIO])
    }

    @Test fun `downloads go to the download manager under plain file names`() = runTest {
        assertEquals(Outcome.Success(2), tools.download("p1", audioOnly = false))
        assertEquals(
            listOf(
                Triple("https://x/1", "vyra_ben_1.mp4", "@ben on VYRA"),
                Triple("https://x/2", "evil_name.jpg", "@ben on VYRA"),
            ),
            downloader.started,
        )
        assertEquals(Outcome.Success(1), tools.download("p1", audioOnly = true))
        assertEquals("vyra_a.m4a", downloader.started.last().second)
    }

    @Test fun `a refused or impossible download says so`() = runTest {
        api.refuseDownload = true
        val refused = tools.download("p1", audioOnly = false) as Outcome.Failure
        assertEquals(403, (refused.error as AppError.Api).status)
        api.refuseDownload = false
        downloader.works = false
        assertEquals(Outcome.Failure(AppError.Unexpected), tools.download("p1", audioOnly = false))
    }

    @Test fun `sharing counts the channel, translating asks for the person's own language`() = runTest {
        assertEquals(Outcome.Success("vyra://posts/p1"), tools.shareLink("p1", ShareChannel.COPY_LINK))
        assertEquals(listOf(ShareDto("copy_link")), api.shares)
        assertEquals(Outcome.Success("Hello"), tools.translateCaption("p1"))
        assertEquals(listOf(TranslateDto("post", "p1", null)), api.translations)
        assertEquals(listOf("p2", "p3"), (tools.similar("p1") as Outcome.Success).data.map { it.id })
    }

    @Test fun `file names stay plain`() {
        assertEquals("a_b.mp4", DefaultPostToolsRepository.safeName("x/a b.mp4"))
        assertEquals("vyra_download", DefaultPostToolsRepository.safeName("/"))
        assertEquals("hidden", DefaultPostToolsRepository.safeName(".hidden"))
    }

    @Test fun `insights put the places with most views first, and unknown ones under other`() = runTest {
        val insights = (tools.insights("p1") as Outcome.Success).data
        assertEquals(listOf(ViewSource.OTHER to 12, ViewSource.FEED to 9), insights.sources)
        assertEquals(21, insights.recentViews)
        assertEquals(listOf(2, 0, 1), listOf(insights.sentInChat, insights.sharedOutside, insights.linksCopied))
    }
}
