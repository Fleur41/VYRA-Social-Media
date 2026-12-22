package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AppealDto
import com.vyra.core.network.DecisionDto
import com.vyra.core.network.ModerationApi
import com.vyra.core.network.NewAppealDto
import com.vyra.core.network.Paths
import com.vyra.core.network.PublicApi
import com.vyra.core.network.SuspensionAppealDto
import com.vyra.core.network.SuspensionTokenDto
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import javax.inject.Inject

enum class DecisionKind { CONTENT_REMOVED, WARNING, SUSPENSION, LIVE_ENDED }

enum class AppealStatus { WAITING, UPHELD, OVERTURNED }

/** [reply] is the moderator's, once decided; it may be empty. */
data class Appeal(val status: AppealStatus, val message: String, val reply: String)

/** What VYRA's moderators decided about this person's account or content. Who reported it is never told. */
data class Decision(
    val id: String,
    val kind: DecisionKind,
    /** `null` for something this version of the app doesn't know. */
    val target: ReportTarget?,
    val reason: ReportReason,
    val note: String,
    /** The text it was about, as it was then; empty for a photo without a caption. */
    val content: String,
    /** When a suspension ends by itself; `null` if it lasts until it's lifted. */
    val until: Instant?,
    val isReversed: Boolean,
    val createdAt: Instant,
    val appeal: Appeal?,
    val canAppeal: Boolean,
)

interface ModerationRepository {
    /** About the signed-in person, newest first. */
    fun decisions(): Flow<PagingData<Decision>>
    suspend fun appeal(decisionId: String, message: String): Outcome<Appeal>

    /** Why someone can't sign in; [token] is from [SignInResult.Suspended]. A 404 means it's over, or the token is too old. */
    suspend fun suspension(token: String): Outcome<Decision>
    suspend fun appealSuspension(token: String, message: String): Outcome<Appeal>

    companion object {
        const val MAX_APPEAL = 1000
    }
}

internal class DefaultModerationRepository @Inject constructor(
    private val api: ModerationApi,
    private val publicApi: PublicApi,
    private val caller: ApiCaller,
) : ModerationRepository {
    override fun decisions() = apiPager(caller, Paths.MY_DECISIONS, api::decisions, DecisionDto::toDecision)

    override suspend fun appeal(decisionId: String, message: String) =
        caller.call { api.appeal(decisionId, NewAppealDto(message.trim())) }.map { it.toAppeal() }

    override suspend fun suspension(token: String) =
        caller.call { publicApi.suspension(SuspensionTokenDto(token)) }.map { it.action.toDecision() }

    override suspend fun appealSuspension(token: String, message: String) =
        caller.call { publicApi.appealSuspension(SuspensionAppealDto(token, message.trim())) }.map { it.toAppeal() }
}

internal fun DecisionDto.toDecision() = Decision(
    id = id,
    kind = when (kind) {
        "suspend" -> DecisionKind.SUSPENSION
        "remove_content" -> DecisionKind.CONTENT_REMOVED
        "end_live" -> DecisionKind.LIVE_ENDED
        else -> DecisionKind.WARNING
    },
    target = ReportTarget.entries.find { it.value == targetType },
    reason = ReportReason.entries.find { it.value == reason } ?: ReportReason.OTHER,
    note = note,
    content = content,
    until = expiresAt?.let(::instant),
    isReversed = reversedAt != null,
    createdAt = instant(createdAt),
    appeal = appeal?.toAppeal(),
    canAppeal = canAppeal,
)

internal fun AppealDto.toAppeal() = Appeal(
    status = when (status) {
        "upheld" -> AppealStatus.UPHELD
        "overturned" -> AppealStatus.OVERTURNED
        else -> AppealStatus.WAITING
    },
    message = message,
    reply = decisionNote,
)
