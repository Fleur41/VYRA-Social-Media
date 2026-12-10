package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.vyra.core.common.AppConfig
import com.vyra.core.common.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What arrives while AURI writes a reply. The last one is always [Done] or [Failed]. */
sealed interface AuriStreamEvent {
    data class Text(val text: String) : AuriStreamEvent

    /** A draft, before the reply is finished. */
    data class Draft(val action: AuriActionDto) : AuriStreamEvent

    /** The reply as saved, which may say it was refused or failed. */
    data class Done(val userMessageId: String, val reply: AuriMessageDto) : AuriStreamEvent

    /** Nothing was saved, or the connection broke: what's been written so far may be kept as "stopped". */
    data class Failed(val error: AppError) : AuriStreamEvent
}

interface AuriStream {
    /** Stopping the collection stops AURI too. */
    fun send(sessionId: String, text: String): Flow<AuriStreamEvent>
}

@JsonClass(generateAdapter = true)
internal data class AuriTextDto(val text: String)

@JsonClass(generateAdapter = true)
internal data class AuriDoneDto(
    @Json(name = "user_message_id") val userMessageId: String,
    @Json(name = "assistant_message") val assistantMessage: AuriMessageDto,
)

@JsonClass(generateAdapter = true)
internal data class AuriErrorDto(val code: String, val message: String)

/** Server-sent events over the signed-in client, which refreshes an expired token before the reply starts. */
internal class OkHttpAuriStream(
    client: OkHttpClient,
    private val baseUrl: String,
    moshi: Moshi,
    private val caller: ApiCaller,
) : AuriStream {

    @Inject constructor(
        client: OkHttpClient,
        config: AppConfig,
        moshi: Moshi,
        caller: ApiCaller,
        bearer: BearerInterceptor,
        refresh: RefreshAuthenticator,
    ) : this(client.withSession(bearer, refresh), config.baseUrl, moshi, caller)

    // A real model can think for a while between two pieces of text.
    private val client = client.newBuilder().readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS).build()
    private val send = moshi.adapter(AuriSendDto::class.java)
    private val text = moshi.adapter(AuriTextDto::class.java)
    private val action = moshi.adapter(AuriActionDto::class.java)
    private val done = moshi.adapter(AuriDoneDto::class.java)
    private val error = moshi.adapter(AuriErrorDto::class.java)

    override fun send(sessionId: String, text: String): Flow<AuriStreamEvent> = flow {
        val request = Request.Builder()
            .url("${baseUrl}api/v1/auri/sessions/$sessionId/messages/stream/")
            // JSON too: refusals before the stream starts come as JSON, and the server won't answer without it.
            .header("Accept", "text/event-stream, application/json")
            .post(send.toJson(AuriSendDto(text)).toRequestBody(JSON))
            .build()
        val call = client.newCall(request)
        // Reading blocks a thread, which doesn't notice the coroutine stopping: closing the call does.
        val stop = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        try {
            receive(call)
        } finally {
            stop.dispose()
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun FlowCollector<AuriStreamEvent>.receive(call: Call) {
        val response = try {
            call.await()
        } catch (_: IOException) {
            emit(AuriStreamEvent.Failed(AppError.Offline))
            return
        }
        response.use {
            if (!it.isSuccessful) {
                emit(AuriStreamEvent.Failed(caller.parse(it.code, it.body.string())))
                return@use
            }
            try {
                readEvents(it.body.source()) { event -> emit(event) }
                // The server always ends with done or error: anything else means the connection broke.
                emit(AuriStreamEvent.Failed(AppError.Offline))
            } catch (_: Finished) {
            } catch (_: IOException) {
                emit(AuriStreamEvent.Failed(AppError.Offline))
            }
        }
    }

    private suspend fun readEvents(source: BufferedSource, emit: suspend (AuriStreamEvent) -> Unit) {
        var name = ""
        val data = StringBuilder()
        while (true) {
            val line = source.readUtf8Line() ?: return
            when {
                line.isEmpty() -> {
                    parse(name, data.toString())?.let { event ->
                        emit(event)
                        if (event is AuriStreamEvent.Done || event is AuriStreamEvent.Failed) throw Finished()
                    }
                    name = ""
                    data.clear()
                }
                line.startsWith("event:") -> name = line.removePrefix("event:").trim()
                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.removePrefix("data:").removePrefix(" "))
                }
            }
        }
    }

    /** `null` for events this version doesn't know, which are skipped. */
    internal fun parse(name: String, data: String): AuriStreamEvent? = try {
        when (name) {
            "delta" -> text.fromJson(data)?.let { AuriStreamEvent.Text(it.text) }
            "action" -> action.fromJson(data)?.let(AuriStreamEvent::Draft)
            "done" -> done.fromJson(data)?.let { AuriStreamEvent.Done(it.userMessageId, it.assistantMessage) }
            "error" -> error.fromJson(data)?.let {
                AuriStreamEvent.Failed(AppError.Api(status = 502, code = it.code, message = it.message))
            }
            else -> null
        }
    } catch (_: JsonDataException) {
        if (name == "done" || name == "error") AuriStreamEvent.Failed(AppError.Unexpected) else null
    } catch (_: IOException) {
        if (name == "done" || name == "error") AuriStreamEvent.Failed(AppError.Unexpected) else null
    }

    private class Finished : IOException()

    private companion object {
        val JSON = "application/json".toMediaType()
        const val READ_TIMEOUT_S = 90L
    }
}

/** Cancelling the coroutine cancels the call, which closes the connection. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) = continuation.resume(response) { _, _, _ ->
                response.close()
            }

            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        },
    )
}
