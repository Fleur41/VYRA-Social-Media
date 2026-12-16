package com.vyra.core.data

import androidx.paging.PagingData
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.HashtagDto
import com.vyra.core.network.Paths
import com.vyra.core.network.RecentSearchDto
import com.vyra.core.network.SearchApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The grids Explore can show above any search. */
sealed interface ExploreFeed {
    data object ForYou : ExploreFeed
    data object Trending : ExploreFeed
    data object Reels : ExploreFeed
    data class Topic(val slug: String) : ExploreFeed
}

data class Hashtag(val name: String, val postCount: Int)

data class Topic(val slug: String, val name: String)

data class SearchTop(val people: List<User>, val hashtags: List<Hashtag>)

/** Something searched for lately: a person, a tag or some words. */
sealed interface RecentSearch {
    data class Person(val user: User) : RecentSearch
    data class Tag(val name: String) : RecentSearch
    data class Words(val text: String) : RecentSearch
}

interface SearchRepository {
    /** Newest first. Kept on this phone only, and forgotten on signing out. */
    val recent: Flow<List<RecentSearch>>
    suspend fun remember(search: RecentSearch)
    suspend fun forget(search: RecentSearch)
    suspend fun forgetAll()

    suspend fun top(query: String): Outcome<SearchTop>
    fun hashtags(query: String): Flow<PagingData<Hashtag>>
    suspend fun topics(): Outcome<List<Topic>>

    suspend fun clear()

    companion object {
        const val MAX_RECENT = 20
    }
}

/** The list after searching for [search] again: at the top, once, and no longer than [SearchRepository.MAX_RECENT]. */
internal fun List<RecentSearch>.adding(search: RecentSearch): List<RecentSearch> =
    (listOf(search) + filterNot { it.sameAs(search) }).take(SearchRepository.MAX_RECENT)

/** A person stays the same person when their name or photo changes; words and tags match without case. */
internal fun RecentSearch.sameAs(other: RecentSearch) = when {
    this is RecentSearch.Person && other is RecentSearch.Person -> user.id == other.user.id
    this is RecentSearch.Tag && other is RecentSearch.Tag -> name.equals(other.name, ignoreCase = true)
    this is RecentSearch.Words && other is RecentSearch.Words -> text.trim().equals(other.text.trim(), ignoreCase = true)
    else -> false
}

@Singleton
internal class DefaultSearchRepository @Inject constructor(
    private val api: SearchApi,
    private val caller: ApiCaller,
    private val preferences: AppPreferences,
    moshi: Moshi,
) : SearchRepository {
    private val adapter = moshi.adapter<List<RecentSearchDto>>(
        Types.newParameterizedType(List::class.java, RecentSearchDto::class.java),
    )

    override val recent: Flow<List<RecentSearch>> = preferences.recentSearches.map(::read)

    private fun read(json: String?): List<RecentSearch> {
        // Something unreadable, from an older version perhaps, is simply forgotten.
        val saved = json?.let { runCatching { adapter.fromJson(it) }.getOrNull() }.orEmpty()
        return saved.mapNotNull { it.toRecent() }
    }

    private suspend fun write(change: (List<RecentSearch>) -> List<RecentSearch>) {
        val next = change(recent.first())
        preferences.setRecentSearches(if (next.isEmpty()) null else adapter.toJson(next.map { it.toDto() }))
    }

    override suspend fun remember(search: RecentSearch) = write { it.adding(search) }

    override suspend fun forget(search: RecentSearch) = write { list -> list.filterNot { it.sameAs(search) } }

    override suspend fun forgetAll() = preferences.setRecentSearches(null)

    override suspend fun top(query: String) = caller.call { api.top(query.trim()) }
        .map { top -> SearchTop(top.users.map { it.toUser() }, top.hashtags.map { it.toHashtag() }) }

    override fun hashtags(query: String) = apiPager(caller, Paths.searchHashtags(query.trim()), api::hashtags) { it.toHashtag() }

    override suspend fun topics() = caller.call { api.topics() }.map { topics -> topics.map { Topic(it.slug, it.name) } }

    override suspend fun clear() = forgetAll()
}

private fun HashtagDto.toHashtag() = Hashtag(name, postCount)

private fun RecentSearchDto.toRecent(): RecentSearch? = when (kind) {
    "person" -> id?.let { RecentSearch.Person(User(it, text, displayName ?: text, avatarUrl, isVerified)) }
    "tag" -> RecentSearch.Tag(text)
    "words" -> RecentSearch.Words(text)
    else -> null
}

private fun RecentSearch.toDto() = when (this) {
    is RecentSearch.Person -> RecentSearchDto("person", user.username, user.id, user.displayName, user.avatarUrl, user.isVerified)
    is RecentSearch.Tag -> RecentSearchDto("tag", name)
    is RecentSearch.Words -> RecentSearchDto("words", text)
}
