package com.vyra.core.data

import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import androidx.core.net.toUri
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.DownloadDto
import com.vyra.core.network.InsightsDto
import com.vyra.core.network.PostToolsApi
import com.vyra.core.network.ShareDto
import com.vyra.core.network.TranslateDto
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** What a long press on a post can do beyond liking and saving. */
enum class PostTool { DOWNLOAD_MEDIA, DOWNLOAD_AUDIO, TRANSLATE, FIND_SIMILAR }

/** Whether a [PostTool] is offered, and if it's shown but can't be used, why. */
enum class ToolAccess {
    ALLOWED,

    /** The creator turned downloads off. */
    TURNED_OFF,

    /** The sound isn't the creator's own, so it can't be taken out of VYRA. */
    NOT_ORIGINAL,

    /** A video still being prepared has nothing to compare yet. */
    NOT_READY,

    /** Not shown at all: there's nothing to do it with (no caption, no sound) or it's switched off on the server. */
    HIDDEN,
}

/** Where a share goes, which the server counts separately. */
enum class ShareChannel(internal val api: String) { EXTERNAL("external"), COPY_LINK("copy_link") }

/** How a post is doing, for its author only. Each person counts once, and who they are isn't known. */
data class PostInsights(
    val views: Int,
    val likes: Int,
    val comments: Int,
    val reposts: Int,
    val saves: Int,
    val shares: Int,
    val sentInChat: Int,
    val sharedOutside: Int,
    val linksCopied: Int,
    /** Where it was seen in the last [recentDays] days, most first and only places it was seen. */
    val sources: List<Pair<ViewSource, Int>>,
    /** Of the people in [sources]. */
    val fromFollowers: Int,
    val recentDays: Int,
) {
    val recentViews: Int get() = sources.sumOf { it.second }
}

interface PostToolsRepository {
    /** Asks the server, which applies the same rules when the action is used. Missing tools are [ToolAccess.HIDDEN]. */
    suspend fun tools(postId: String): Outcome<Map<PostTool, ToolAccess>>

    /**
     * Starts downloading a post's photos and videos, or a reel's sound, into Downloads/VYRA.
     * Android shows the progress and keeps going after the app closes. Returns how many files.
     */
    suspend fun download(postId: String, audioOnly: Boolean): Outcome<Int>

    /** The link to send, after counting the share. */
    suspend fun shareLink(postId: String, channel: ShareChannel): Outcome<String>

    /** The caption in the person's translation language. The original is never changed. */
    suspend fun translateCaption(postId: String): Outcome<String>

    /** Public posts that look alike, best first. */
    suspend fun similar(postId: String): Outcome<List<Post>>

    /** Refused for other people's posts. */
    suspend fun insights(postId: String): Outcome<PostInsights>
}

/** Hands files to Android's download manager. */
interface FileDownloader {
    /** False if Android has no download manager (it can be turned off). */
    fun start(url: String, fileName: String, description: String): Boolean
}

@Singleton
internal class DefaultPostToolsRepository @Inject constructor(
    private val api: PostToolsApi,
    private val caller: ApiCaller,
    private val downloader: FileDownloader,
) : PostToolsRepository {
    override suspend fun tools(postId: String) = caller.call { api.actions(postId) }.map { actions ->
        val byName = actions.associateBy { it.action }
        PostTool.entries.associateWith { tool ->
            val action = byName[tool.api]
            when {
                action == null -> ToolAccess.HIDDEN
                action.enabled -> ToolAccess.ALLOWED
                else -> when (action.reason) {
                    "creator_disabled_downloads", "creator_disabled_audio_download" -> ToolAccess.TURNED_OFF
                    "audio_not_licensed_for_export" -> ToolAccess.NOT_ORIGINAL
                    "media_not_ready" -> ToolAccess.NOT_READY
                    else -> ToolAccess.HIDDEN
                }
            }
        }
    }

    override suspend fun download(postId: String, audioOnly: Boolean): Outcome<Int> {
        val links = caller.call { if (audioOnly) api.downloadAudio(postId) else api.download(postId) }
        return when (links) {
            is Outcome.Failure -> links
            is Outcome.Success -> start(links.data)
        }
    }

    private fun start(links: DownloadDto): Outcome<Int> {
        if (links.items.isEmpty()) return Outcome.Failure(AppError.Unexpected)
        val started = links.items.all { downloader.start(it.url, safeName(it.filename), links.attribution) }
        return if (started) Outcome.Success(links.items.size) else Outcome.Failure(AppError.Unexpected)
    }

    override suspend fun shareLink(postId: String, channel: ShareChannel) =
        caller.call { api.share(postId, ShareDto(channel.api)) }.map { it.shareUrl }

    override suspend fun translateCaption(postId: String) =
        caller.call { api.translate(TranslateDto(targetType = "post", targetId = postId)) }.map { it.translatedText }

    override suspend fun similar(postId: String) =
        caller.call { api.similar(postId) }.map { found -> found.results.map { it.post.toPost() } }

    override suspend fun insights(postId: String) = caller.call { api.insights(postId) }.map { it.toInsights() }

    private val PostTool.api
        get() = when (this) {
            PostTool.DOWNLOAD_MEDIA -> "download_media"
            PostTool.DOWNLOAD_AUDIO -> "download_audio"
            PostTool.TRANSLATE -> "translate_caption"
            PostTool.FIND_SIMILAR -> "find_similar"
        }

    companion object {
        /** The server picks the name; this keeps it to a plain file name all the same. */
        internal fun safeName(name: String): String {
            val clean = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
            return clean.ifEmpty { "vyra_download" }.take(100)
        }
    }
}

private fun InsightsDto.toInsights() = PostInsights(
    views = views,
    likes = likes,
    comments = comments,
    reposts = reposts,
    saves = saves,
    shares = shares,
    sentInChat = sharesByChannel["message"] ?: 0,
    sharedOutside = sharesByChannel[ShareChannel.EXTERNAL.api] ?: 0,
    linksCopied = sharesByChannel[ShareChannel.COPY_LINK.api] ?: 0,
    sources = viewsBySource.entries
        // A place this version doesn't know yet still counts.
        .groupBy({ (name, _) -> ViewSource.entries.find { it.api == name } ?: ViewSource.OTHER }, { it.value })
        .map { (source, counts) -> source to counts.sum() }
        .filter { it.second > 0 }
        .sortedByDescending { it.second },
    fromFollowers = viewsFromFollowers,
    recentDays = recentDays,
)

internal class SystemFileDownloader @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : FileDownloader {
    override fun start(url: String, fileName: String, description: String): Boolean {
        val manager = context.getSystemService(DownloadManager::class.java) ?: return false
        val request = DownloadManager.Request(url.toUri())
            .setTitle(fileName)
            .setDescription(description)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "$FOLDER/$fileName")
        return try {
            manager.enqueue(request)
            true
        } catch (_: IllegalArgumentException) {
            // The download manager app is disabled.
            false
        } catch (_: SecurityException) {
            // Android 8 and 9 need permission to write to Downloads, asked for before this.
            false
        }
    }

    companion object {
        const val FOLDER = "VYRA"
    }
}
