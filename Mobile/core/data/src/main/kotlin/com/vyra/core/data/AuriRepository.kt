package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AuriApi
import com.vyra.core.network.AuriDraftConfirmer
import com.vyra.core.network.AuriDraftEditDto
import com.vyra.core.network.AuriFeedbackDto
import com.vyra.core.network.AuriSettingsDto
import com.vyra.core.network.AuriStream
import com.vyra.core.network.AuriStreamEvent
import com.vyra.core.network.NewAuriSessionDto
import com.vyra.core.network.Paths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** What arrives while AURI writes. The last one is always [Done] or [Failed]. */
sealed interface AuriReplyEvent {
    data class Text(val text: String) : AuriReplyEvent
    data class Draft(val draft: AuriDraft) : AuriReplyEvent
    data class Done(val questionId: String, val reply: AuriMessage) : AuriReplyEvent
    data class Failed(val error: AppError) : AuriReplyEvent
}

/** Newest first. [next] is `null` on the last page. */
data class AuriPage(val messages: List<AuriMessage>, val next: String?)

/**
 * Conversations with AURI. They live on the server, which keeps them only if the person wants
 * ("Keep history"); nothing is saved on the phone.
 */
interface AuriRepository {
    suspend fun status(): Outcome<AuriStatus>
    suspend fun context(): Outcome<AuriContext>
    suspend fun settings(): Outcome<AuriSettings>

    /** Only the values given change. */
    suspend fun updateSettings(
        enabled: Boolean? = null,
        saveHistory: Boolean? = null,
        personalization: Boolean? = null,
    ): Outcome<AuriSettings>

    fun sessions(): Flow<PagingData<AuriSession>>

    /** The conversation used most recently, if there is one. */
    suspend fun latestSession(): Outcome<AuriSession?>
    suspend fun newSession(): Outcome<AuriSession>
    suspend fun deleteSession(id: String): Outcome<Unit>

    /** Every conversation. Drafts still waiting are cancelled; what was already done stays done. */
    suspend fun deleteHistory(): Outcome<Unit>

    /** The newest messages first, or the page at [next]. */
    suspend fun messages(sessionId: String, next: String? = null): Outcome<AuriPage>

    /** Stopping the collection stops AURI, which keeps what it wrote so far as "stopped". */
    fun send(sessionId: String, text: String): Flow<AuriReplyEvent>

    /** Writes the latest reply again; the old one is gone. */
    suspend fun retry(replyId: String): Outcome<AuriMessage>
    suspend fun feedback(replyId: String, feedback: AuriFeedback, note: String = ""): Outcome<Unit>

    suspend fun editDraft(draft: AuriDraft, text: String): Outcome<AuriDraft>

    /** A draft that couldn't be done is a success marked [AuriDraftStatus.FAILED], with the reason. */
    suspend fun confirm(draftId: String): Outcome<AuriDraft>
    suspend fun cancel(draftId: String): Outcome<AuriDraft>
}

@Singleton
internal class DefaultAuriRepository @Inject constructor(
    private val api: AuriApi,
    private val stream: AuriStream,
    private val confirmer: AuriDraftConfirmer,
    private val caller: ApiCaller,
) : AuriRepository {

    override suspend fun status() = caller.call { api.status() }.map { it.toStatus() }

    override suspend fun context() = caller.call { api.context() }.map { AuriContext(it.context, it.neverUsed) }

    override suspend fun settings() = caller.call { api.settings() }.map { it.toSettings() }

    override suspend fun updateSettings(enabled: Boolean?, saveHistory: Boolean?, personalization: Boolean?) =
        caller.call { api.updateSettings(AuriSettingsDto(enabled, saveHistory, personalization)) }.map { it.toSettings() }

    override fun sessions() = apiPager(caller, Paths.AURI_SESSIONS, api::sessions) { it.toSession() }

    override suspend fun latestSession() =
        caller.call { api.sessions(Paths.AURI_SESSIONS) }.map { page -> page.results.firstOrNull()?.toSession() }

    override suspend fun newSession() = caller.call { api.newSession(NewAuriSessionDto()) }.map { it.toSession() }

    override suspend fun deleteSession(id: String) = caller.call { api.deleteSession(id) }

    override suspend fun deleteHistory() = caller.call { api.deleteHistory() }

    override suspend fun messages(sessionId: String, next: String?) =
        caller.call { api.messages(next ?: Paths.auriMessages(sessionId)) }
            .map { page -> AuriPage(page.results.map { it.toMessage() }, page.nextPath) }

    override fun send(sessionId: String, text: String): Flow<AuriReplyEvent> =
        stream.send(sessionId, text).map { event ->
            when (event) {
                is AuriStreamEvent.Text -> AuriReplyEvent.Text(event.text)
                is AuriStreamEvent.Draft -> AuriReplyEvent.Draft(event.action.toDraft())
                is AuriStreamEvent.Done -> AuriReplyEvent.Done(event.userMessageId, event.reply.toMessage())
                is AuriStreamEvent.Failed -> AuriReplyEvent.Failed(event.error)
            }
        }

    override suspend fun retry(replyId: String) =
        caller.call { api.retry(replyId) }.map { it.assistantMessage.toMessage() }

    override suspend fun feedback(replyId: String, feedback: AuriFeedback, note: String) =
        caller.call { api.feedback(replyId, AuriFeedbackDto(feedback.api, note)) }

    override suspend fun editDraft(draft: AuriDraft, text: String): Outcome<AuriDraft> {
        val edit = when (draft.kind?.field) {
            "caption" -> AuriDraftEditDto(caption = text)
            "body" -> AuriDraftEditDto(body = text)
            "message" -> AuriDraftEditDto(message = text)
            else -> return Outcome.Success(draft)
        }
        return caller.call { api.editAction(draft.id, edit) }.map { it.toDraft() }
    }

    override suspend fun confirm(draftId: String) = caller.call { confirmer.confirm(draftId) }.map { it.toDraft() }

    override suspend fun cancel(draftId: String) = caller.call { api.cancelAction(draftId) }.map { it.toDraft() }

    private fun AuriSettingsDto.toSettings() =
        AuriSettings(auriEnabled ?: true, saveHistory ?: true, personalizationEnabled ?: false)
}
