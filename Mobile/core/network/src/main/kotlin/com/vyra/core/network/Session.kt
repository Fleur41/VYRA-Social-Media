package com.vyra.core.network

import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// OkHttp calls both classes on its own background threads, so runBlocking never blocks the UI.

internal class BearerInterceptor @Inject constructor(private val store: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val tokens = runBlocking { store.current() } ?: return chain.proceed(chain.request())
        return chain.proceed(chain.request().withToken(tokens))
    }
}

/**
 * Refreshes an expired access token once and repeats the request.
 *
 * The server revokes a refresh token as soon as it's used, so refreshes run one at a time and
 * requests that were waiting reuse the new token. Only a refusal from the server ends the session:
 * being offline or a server fault keeps the person signed in.
 */
@Singleton
internal class RefreshAuthenticator @Inject constructor(
    private val store: TokenStore,
    private val api: PublicApi,
) : Authenticator {

    @Synchronized
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null
        val current = runBlocking { store.current() } ?: return null
        if (response.request.header(AUTHORIZATION) != bearer(current)) {
            return response.request.withToken(current)
        }
        val answer = try {
            api.refresh(RefreshRequest(current.refresh)).execute()
        } catch (_: IOException) {
            return null
        }
        val body = answer.body()
        if (body == null) {
            if (answer.code() in REFUSED) runBlocking { store.clearIf(current) }
            return null
        }
        val fresh = Tokens(body.access, body.refresh)
        val stored = runBlocking { store.replace(current, fresh) }
        return if (stored) response.request.withToken(fresh) else null
    }

    private companion object {
        val REFUSED = setOf(400, 401, 403)
    }
}

private const val AUTHORIZATION = "Authorization"

private fun bearer(tokens: Tokens) = "Bearer ${tokens.access}"

private fun Request.withToken(tokens: Tokens) = newBuilder().header(AUTHORIZATION, bearer(tokens)).build()
