package com.vyra.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.database.AccountDao
import com.vyra.core.database.AccountEntity
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommentDto
import com.vyra.core.network.AltTextEditDto
import com.vyra.core.network.LikeStateDto
import com.vyra.core.network.RepostStateDto
import com.vyra.core.network.MediaDto
import com.vyra.core.network.NewCommentDto
import com.vyra.core.network.NewPostDto
import com.vyra.core.network.NewReelDto
import com.vyra.core.network.OnboardingApi
import com.vyra.core.network.OnboardingSettingsDto
import com.vyra.core.network.PostIdsDto
import com.vyra.core.network.RemovedDto
import com.vyra.core.network.MyCommentDto
import com.vyra.core.network.CommentIdsDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.PostApi
import com.vyra.core.network.SoundChangeDto
import com.vyra.core.network.SoundDto
import com.vyra.core.network.PostDto
import com.vyra.core.network.PostEditDto
import com.vyra.core.network.TrendingHashtagDto
import com.vyra.core.network.UserDto
import com.vyra.core.network.ViewsDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

private fun authored(id: String, author: String) = PostDto(
    id = id, author = UserDto("id-$author", author, author, null, false), caption = "", mentions = emptyList(),
    media = emptyList(), repostOf = null, commentsEnabled = true, locationName = "", likeCount = 0,
    likedBy = emptyList(), commentCount = 0, viewerHasLiked = false, viewerHasSaved = false, isOwn = false,
    editedAt = null, createdAt = "2026-12-10T09:00:00Z",
)

private class FakeOnboardingApi : OnboardingApi {
    var completed: Boolean? = false
    var fails = false
    val sent = mutableListOf<OnboardingSettingsDto>()
    var asked = 0

    override suspend fun settings(): OnboardingSettingsDto {
        asked++
        if (fails) throw IOException()
        return OnboardingSettingsDto(onboardingCompleted = completed)
    }
    override suspend fun update(body: OnboardingSettingsDto) = body.also { sent += it }
    override suspend fun trendingHashtags() = listOf(TrendingHashtagDto("#Music"), TrendingHashtagDto("music"), TrendingHashtagDto(" "))
}

private class TrendingPosts : PostApi {
    override suspend fun posts(path: String) = PageDto(
        null,
        listOf(authored("1", "amina"), authored("2", "me"), authored("3", "amina"), authored("4", "ben")),
    )
    override suspend fun post(id: String): PostDto = error("unused")
    override suspend fun delete(id: String) = Unit
    override suspend fun upload(body: RequestBody): MediaDto = error("unused")
    override suspend fun describe(id: String, body: AltTextEditDto): MediaDto = error("unused")
    override suspend fun repost(id: String): PostDto = error("unused")
    override suspend fun unrepost(id: String): RepostStateDto = error("unused")
    override suspend fun create(body: NewPostDto): PostDto = error("unused")
    override suspend fun edit(id: String, body: PostEditDto): PostDto = error("unused")
    override suspend fun sound(id: String): SoundDto = error("unused")
    override suspend fun changeSound(id: String, body: SoundChangeDto): SoundDto = error("unused")
    override suspend fun createReel(body: NewReelDto): PostDto = error("unused")
    override suspend fun recordViews(body: ViewsDto) = Unit
    override suspend fun like(id: String): LikeStateDto = error("unused")
    override suspend fun unlike(id: String): LikeStateDto = error("unused")
    override suspend fun save(id: String) = Unit
    override suspend fun unsave(id: String) = Unit
    override suspend fun unhide(id: String) = Unit
    override suspend fun removeLikes(body: PostIdsDto): RemovedDto = error("unused")
    override suspend fun clearViewed() = RemovedDto(1)
    override suspend fun myComments(path: String): PageDto<MyCommentDto> = error("unused")
    override suspend fun removeComments(body: CommentIdsDto): RemovedDto = error("unused")
    override suspend fun hide(id: String) = Unit
    override suspend fun comments(path: String): PageDto<CommentDto> = error("unused")
    override suspend fun comment(postId: String, body: NewCommentDto): CommentDto = error("unused")
    override suspend fun deleteComment(id: String) = Unit
    override suspend fun approveComment(id: String): CommentDto = error("unused")
    override suspend fun likeComment(id: String) = LikeStateDto(true, 1)
    override suspend fun unlikeComment(id: String) = LikeStateDto(false, 0)
}

private object SignedIn : AccountDao {
    private val account = AccountEntity("id-me", "me", "", true, "Me", null, false, "", "", "", false, 0, 0, 0)
    override fun observe(): Flow<AccountEntity?> = flowOf(account)
    override suspend fun insert(account: AccountEntity) = Unit
    override suspend fun clear() = Unit
}

class OnboardingRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val api = FakeOnboardingApi()

    private fun TestScope.repository(): OnboardingRepository {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("p.preferences_pb") }
        return DefaultOnboardingRepository(api, TrendingPosts(), ApiCaller(Moshi.Builder().build()), SignedIn, AppPreferences(store))
    }

    @Test fun `once done, the server isn't asked again`() = runTest {
        val repository = repository()
        api.completed = true
        assertFalse(repository.isNeeded())
        assertFalse(repository.isNeeded())
        assertEquals(1, api.asked)
    }

    @Test fun `finishing remembers it on this phone`() = runTest {
        val repository = repository()
        assertTrue(repository.isNeeded())
        repository.finish(emptyList(), personalization = false)
        assertFalse(repository.isNeeded())
        assertEquals(1, api.asked)
    }

    @Test fun `offline lets the person in, and asks again next time`() = runTest {
        val repository = repository()
        api.fails = true
        assertFalse(repository.isNeeded())
        api.fails = false
        assertTrue(repository.isNeeded())
    }

    @Test fun `skipping sends nothing that would clear earlier choices`() = runTest {
        repository().finish(emptyList(), personalization = false)
        assertEquals(listOf(OnboardingSettingsDto(onboardingCompleted = true)), api.sent)
    }

    @Test fun `choices are sent with the opt-in`() = runTest {
        val result = repository().finish(listOf("music", "art"), personalization = true)
        assertTrue(result is Outcome.Success)
        assertEquals(OnboardingSettingsDto(listOf("music", "art"), true, true), api.sent.single())
    }

    @Test fun `trending tags are cleaned up and people listed once, without the person`() = runTest {
        val repository = repository()
        assertEquals(listOf("music"), repository.trendingInterests())
        assertEquals(listOf("amina", "ben"), repository.suggestedPeople().map { it.username })
    }
}
