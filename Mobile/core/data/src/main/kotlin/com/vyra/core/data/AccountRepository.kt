package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.database.AccountDao
import com.vyra.core.network.AccountApi
import com.vyra.core.network.ApiCaller
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

interface AccountRepository {
    /** The cached profile; updates after [refresh]. */
    val account: Flow<Account?>

    suspend fun refresh(): Outcome<Unit>
}

internal class DefaultAccountRepository @Inject constructor(
    private val api: AccountApi,
    private val caller: ApiCaller,
    private val dao: AccountDao,
) : AccountRepository {

    override val account = dao.observe().map { it?.toAccount() }

    override suspend fun refresh(): Outcome<Unit> = when (val result = caller.call { api.me() }) {
        is Outcome.Success -> Outcome.Success(dao.replace(result.data.toEntity()))
        is Outcome.Failure -> result
    }
}
