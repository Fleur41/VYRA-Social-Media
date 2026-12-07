package com.vyra.core.network

import com.squareup.moshi.Moshi
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.atomic.AtomicInteger

class SessionTest {
    private class MemoryTokenStore(initial: Tokens?) : TokenStore {
        override val tokens = MutableStateFlow(initial)
        override suspend fun current() = tokens.value
        override suspend fun save(tokens: Tokens) { this.tokens.value = tokens }
        override suspend fun replace(old: Tokens, new: Tokens) = tokens.compareAndSet(old, new)
        override suspend fun clearIf(old: Tokens) { tokens.compareAndSet(old, null) }
        override suspend fun clear() { tokens.value = null }
    }

    private val server = MockWebServer()
    private val old = Tokens("old", "refresh-old")
    private val fresh = Tokens("new", "refresh-new")
    private val store = MemoryTokenStore(old)
    private val refreshes = AtomicInteger()
    private var refreshAnswer: () -> MockResponse =
        { json(200, """{"access":"new","refresh":"refresh-new"}""") }
    private lateinit var api: AccountApi

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.url.encodedPath.endsWith("token/refresh/") -> {
                    refreshes.incrementAndGet()
                    refreshAnswer()
                }
                request.headers["Authorization"] == "Bearer new" -> json(200, ME)
                else -> json(401, """{"error":{"code":"token_not_valid","message":"","details":{}}}""")
            }
        }
        server.start()
        val base = OkHttpClient()
        val public = retrofit(base).create(PublicApi::class.java)
        val session = base.withSession(BearerInterceptor(store), RefreshAuthenticator(store, public))
        api = retrofit(session).create(AccountApi::class.java)
    }

    @After fun stop() = server.close()

    @Test fun `an expired token is refreshed and the request repeated`() = runBlocking {
        assertEquals("amina", api.me().username)
        assertEquals(fresh, store.current())
    }

    @Test fun `requests that fail together refresh only once`() = runBlocking {
        List(5) { async(Dispatchers.IO) { api.me() } }.awaitAll()
        assertEquals(1, refreshes.get())
    }

    @Test fun `a refused refresh ends the session`() = runBlocking {
        refreshAnswer = { json(401, "{}") }
        assertEquals(401, failure())
        assertNull(store.current())
    }

    @Test fun `a server fault during refresh keeps the session`() = runBlocking {
        refreshAnswer = { json(503, "{}") }
        assertEquals(401, failure())
        assertEquals(old, store.current())
    }

    @Test fun `signing out during a refresh stays signed out`() = runBlocking {
        refreshAnswer = {
            store.tokens.value = null
            json(200, """{"access":"new","refresh":"refresh-new"}""")
        }
        assertEquals(401, failure())
        assertNull(store.current())
    }

    private suspend fun failure(): Int = try {
        api.me()
        200
    } catch (e: HttpException) {
        e.code()
    }

    private fun retrofit(client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(server.url("/"))
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().build()))
        .build()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).body(body).build()

    private companion object {
        const val ME = """{"id":"1","username":"amina","email":"a@example.com","email_verified":true,
            "display_name":"Amina","avatar_url":null,"is_verified":false,"bio":"","website":"","location":"",
            "is_private":false,"posts_count":0,"followers_count":0,"following_count":0}"""
    }
}
