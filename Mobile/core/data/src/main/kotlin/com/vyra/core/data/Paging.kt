package com.vyra.core.data

import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import com.vyra.core.common.AppError
import com.vyra.core.common.AppException
import com.vyra.core.common.Outcome
import com.vyra.core.database.PostDao
import com.vyra.core.database.PostEntity
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.PageDto
import com.vyra.core.network.PostDto
import kotlinx.coroutines.flow.Flow

internal val pagingConfig = PagingConfig(pageSize = 20, prefetchDistance = 5, enablePlaceholders = false)

/** Fills a cached list of posts from the server. The cache shows while the first page loads. */
@OptIn(ExperimentalPagingApi::class)
internal class PostListMediator(
    private val list: String,
    private val firstPage: String,
    private val caller: ApiCaller,
    private val dao: PostDao,
    private val load: suspend (String) -> PageDto<PostDto>,
    private val toEntity: (PostDto) -> PostEntity,
) : RemoteMediator<Int, PostEntity>() {

    override suspend fun load(loadType: LoadType, state: PagingState<Int, PostEntity>): MediatorResult {
        val path = when (loadType) {
            LoadType.REFRESH -> firstPage
            LoadType.PREPEND -> return MediatorResult.Success(endOfPaginationReached = true)
            LoadType.APPEND -> dao.state(list)?.next ?: return MediatorResult.Success(endOfPaginationReached = true)
        }
        return when (val page = caller.call { load(path) }) {
            is Outcome.Success -> {
                val next = page.data.nextPath
                dao.savePage(list, page.data.results.map(toEntity), next, replace = loadType == LoadType.REFRESH)
                MediatorResult.Success(endOfPaginationReached = next == null)
            }
            is Outcome.Failure -> {
                // No longer allowed to see this list: old copies must go too.
                if (page.error.isRefusal) dao.clearList(list)
                MediatorResult.Error(AppException(page.error))
            }
        }
    }
}

internal val AppError.isRefusal get() = this is AppError.Api && status in setOf(403, 404)

/** Lists that aren't cached: comments and people. */
internal class ApiPagingSource<D : Any, T : Any>(
    private val caller: ApiCaller,
    private val first: suspend () -> PageDto<D>,
    private val next: suspend (String) -> PageDto<D>,
    private val map: (D) -> T,
) : PagingSource<String, T>() {

    override fun getRefreshKey(state: PagingState<String, T>): String? = null

    override suspend fun load(params: LoadParams<String>): LoadResult<String, T> {
        val key = params.key
        return when (val page = caller.call { if (key == null) first() else next(key) }) {
            is Outcome.Success -> LoadResult.Page(page.data.results.map(map), prevKey = null, nextKey = page.data.nextPath)
            is Outcome.Failure -> LoadResult.Error(AppException(page.error))
        }
    }
}

/** The most ids the server takes in one clean-up request. */
internal const val MAX_IDS = 100

/** Sends [items] one after another and stops at the first that fails. */
internal suspend fun <T> inTurn(items: List<T>, send: suspend (T) -> Outcome<Unit>): Outcome<Unit> {
    for (item in items) {
        val result = send(item)
        if (result is Outcome.Failure) return result
    }
    return Outcome.Success(Unit)
}

internal fun <D : Any, T : Any> apiPager(
    caller: ApiCaller,
    path: String,
    load: suspend (String) -> PageDto<D>,
    map: (D) -> T,
): Flow<PagingData<T>> =
    Pager(pagingConfig) { ApiPagingSource(caller, first = { load(path) }, next = load, map = map) }.flow
