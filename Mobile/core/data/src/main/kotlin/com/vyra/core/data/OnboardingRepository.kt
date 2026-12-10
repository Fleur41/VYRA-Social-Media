package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.OnboardingApi
import com.vyra.core.network.OnboardingSettingsDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PostApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The first steps after signing up: interests, and people to follow so Home isn't empty. */
interface OnboardingRepository {
    /** The signed-in account's id, or null. Onboarding is checked again for each account. */
    val account: Flow<String?>

    /**
     * Whether to show onboarding. The server is asked only until it's done on this phone, and a
     * failure counts as no: nobody is kept out of the app for being offline.
     */
    suspend fun isNeeded(): Boolean

    /** Hashtags in use now, without '#'. Empty when there are none or they can't be loaded. */
    suspend fun trendingInterests(): List<String>

    /** The authors of trending posts, not counting the person. Empty when there are none. */
    suspend fun suggestedPeople(): List<User>

    /**
     * Saves what was chosen and marks onboarding done. Interests and personalization are only
     * sent when chosen, so skipping never clears what's already set.
     */
    suspend fun finish(interests: List<String>, personalization: Boolean): Outcome<Unit>

    companion object {
        /** The server keeps at most this many. */
        const val MAX_INTERESTS = 30
        const val MAX_PEOPLE = 12
    }
}

@Singleton
internal class DefaultOnboardingRepository @Inject constructor(
    private val api: OnboardingApi,
    private val posts: PostApi,
    private val caller: ApiCaller,
    private val accounts: AccountDao,
    private val preferences: AppPreferences,
) : OnboardingRepository {
    override val account = accounts.observe().map { it?.id }.distinctUntilChanged()

    override suspend fun isNeeded(): Boolean {
        val id = account.first() ?: return false
        if (preferences.isOnboarded(id)) return false
        val settings = caller.call { api.settings() } as? Outcome.Success ?: return false
        if (settings.data.onboardingCompleted == true) preferences.setOnboarded(id)
        return settings.data.onboardingCompleted == false
    }

    override suspend fun trendingInterests(): List<String> =
        (caller.call { api.trendingHashtags() } as? Outcome.Success)?.data.orEmpty()
            .map { it.name.trim().removePrefix("#").lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

    override suspend fun suggestedPeople(): List<User> {
        val me = account.first()
        val page = caller.call { posts.posts(Paths.TRENDING_POSTS) } as? Outcome.Success ?: return emptyList()
        return page.data.results.map { it.author.toUser() }
            .filter { it.id != me }
            .distinctBy { it.id }
            .take(OnboardingRepository.MAX_PEOPLE)
    }

    override suspend fun finish(interests: List<String>, personalization: Boolean): Outcome<Unit> {
        val body = OnboardingSettingsDto(
            interests = interests.take(OnboardingRepository.MAX_INTERESTS).ifEmpty { null },
            personalizationEnabled = true.takeIf { personalization },
            onboardingCompleted = true,
        )
        return caller.call { api.update(body) }.map { account.first()?.let { preferences.setOnboarded(it) } ?: Unit }
    }
}
