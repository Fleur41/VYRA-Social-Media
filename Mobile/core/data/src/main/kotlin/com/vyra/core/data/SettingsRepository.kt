package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.AppConfig
import com.vyra.core.common.Outcome
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import com.vyra.core.common.map
import com.vyra.core.network.AcceptLegalDto
import com.vyra.core.network.AccountDeleteDto
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CurrentLegalDocumentDto
import com.vyra.core.network.DataExportDto
import com.vyra.core.network.ExportRequestDto
import com.vyra.core.network.NewProblemDto
import com.vyra.core.network.PasswordChangeDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ProblemDto
import com.vyra.core.network.SecurityEventDto
import com.vyra.core.network.SettingsApi
import kotlinx.coroutines.flow.Flow
import retrofit2.HttpException
import java.time.Instant
import javax.inject.Inject

data class SignedInDevice(
    val id: String,
    /** Empty when the device didn't say. */
    val name: String,
    val platform: String,
    val appVersion: String,
    val ipAddress: String?,
    val signedInAt: Instant,
    val lastSeenAt: Instant?,
    val isThisDevice: Boolean,
)

enum class SecurityEventKind(internal val api: String) {
    REGISTER("register"),
    LOGIN("login"),
    LOGIN_FAILED("login_failed"),
    LOGOUT("logout"),
    LOGOUT_ALL("logout_all"),
    PASSWORD_CHANGED("password_changed"),
    PASSWORD_RESET_REQUESTED("password_reset_requested"),
    PASSWORD_RESET("password_reset"),
    PRIVACY_CHANGED("privacy_changed"),
    DATA_EXPORT_REQUESTED("data_export_requested"),
    SESSION_REVOKED("session_revoked"),
    EMAIL_VERIFIED("email_verified"),
    EMAIL_CHANGE_REQUESTED("email_change_requested"),
    EMAIL_CHANGED("email_changed"),
    TWO_FACTOR_ENABLED("two_factor_enabled"),
    TWO_FACTOR_DISABLED("two_factor_disabled"),
    TWO_FACTOR_FAILED("two_factor_failed"),
    TWO_FACTOR_RECOVERY_USED("two_factor_recovery_used"),
    SOCIAL_LINKED("social_linked"),
    SOCIAL_UNLINKED("social_unlinked"),
}

/** Something that happened to the account's security. */
data class SecurityEvent(
    val id: String,
    /** `null` for kinds added to the server after this version of the app. */
    val kind: SecurityEventKind?,
    /** Empty when the device didn't say, or it wasn't done from one. */
    val deviceName: String,
    val platform: String,
    val ipAddress: String?,
    val at: Instant,
)

data class CurrentLegalDocument(val id: String, val title: String, val url: String, val changes: String)

data class LegalStatus(
    /** New versions to accept before going on. */
    val pending: List<CurrentLegalDocument>,
    val current: List<CurrentLegalDocument>,
)

enum class ProblemCategory(internal val api: String) {
    BUG("bug"),
    ACCOUNT("account"),
    PRIVACY("privacy"),
    FEEDBACK("feedback"),
    OTHER("other"),
    ;

    internal companion object {
        fun of(value: String) = entries.find { it.api == value } ?: OTHER
    }
}

enum class ProblemStatus { OPEN, IN_PROGRESS, CLOSED }

data class ProblemReport(
    val id: String,
    val category: ProblemCategory,
    val description: String,
    val status: ProblemStatus,
    val reply: String,
    val createdAt: Instant,
)

enum class ExportStatus { PREPARING, READY, FAILED, EXPIRED }

data class DataExport(
    val status: ExportStatus,
    val sizeBytes: Long?,
    val requestedAt: Instant,
    /** When a ready one is deleted. */
    val expiresAt: Instant?,
    val downloadUrl: String?,
)

/** What this phone is, sent with a problem so it can be reproduced. */
data class DeviceDetails(val model: String, val osVersion: String)

interface SettingsRepository {
    suspend fun devices(): Outcome<List<SignedInDevice>>
    suspend fun signOutDevice(id: String): Outcome<Unit>

    /** Newest first. */
    fun securityEvents(): Flow<PagingData<SecurityEvent>>

    /** Every device, this one too. */
    suspend fun signOutEverywhere(): Outcome<Unit>

    /** Accounts made with Google have none until they set one. */
    suspend fun hasPassword(): Outcome<Boolean>

    /** Other devices are signed out; this one stays signed in. */
    suspend fun changePassword(current: String?, new: String): Outcome<Unit>

    /** For good. Signs out once it's done. */
    suspend fun deleteAccount(password: String): Outcome<Unit>

    /** The latest copy of the person's data, or `null` if they never asked for one. */
    suspend fun latestExport(): Outcome<DataExport?>

    /** Prepared in the background; a notification says when it's ready. */
    suspend fun requestExport(password: String): Outcome<DataExport>

    suspend fun legal(): Outcome<LegalStatus>
    suspend fun acceptLegal(ids: List<String>): Outcome<Unit>

    suspend fun reportProblem(category: ProblemCategory, description: String, device: DeviceDetails): Outcome<Unit>
    fun problems(): Flow<PagingData<ProblemReport>>
}

internal class DefaultSettingsRepository @Inject constructor(
    private val api: SettingsApi,
    private val caller: ApiCaller,
    private val tokenStore: TokenStore,
    private val auth: AuthRepository,
    private val config: AppConfig,
) : SettingsRepository {

    override suspend fun devices() = caller.call { api.sessions() }.map { sessions ->
        sessions.map {
            SignedInDevice(
                id = it.id,
                name = it.deviceName,
                platform = it.platform,
                appVersion = it.appVersion,
                ipAddress = it.ipAddress,
                signedInAt = instant(it.createdAt),
                lastSeenAt = it.lastSeenAt?.let(::instant),
                isThisDevice = it.isCurrent,
            )
        }.sortedByDescending { it.isThisDevice }
    }

    override suspend fun signOutDevice(id: String) = caller.call { api.endSession(id) }

    override fun securityEvents() = apiPager(caller, Paths.SECURITY_EVENTS, api::securityEvents) { it: SecurityEventDto ->
        SecurityEvent(
            id = it.id,
            kind = SecurityEventKind.entries.find { kind -> kind.api == it.eventType },
            deviceName = it.deviceName,
            platform = it.platform,
            ipAddress = it.ipAddress,
            at = instant(it.createdAt),
        )
    }

    override suspend fun signOutEverywhere() = caller.call { api.logoutAll() }.map { endHere() }

    override suspend fun hasPassword() = caller.call { api.passwordState() }.map { it.hasPassword }

    override suspend fun changePassword(current: String?, new: String): Outcome<Unit> {
        val old = tokenStore.current()
        return caller.call { api.changePassword(PasswordChangeDto(current, new)) }.map { tokens ->
            // The old tokens no longer work, so the new ones take their place.
            val fresh = Tokens(tokens.access, tokens.refresh)
            if (old == null || !tokenStore.replace(old, fresh)) tokenStore.save(fresh)
        }
    }

    override suspend fun deleteAccount(password: String) =
        caller.call { api.deleteAccount(AccountDeleteDto(password)) }.map { endHere() }

    override suspend fun latestExport() = caller.call {
        val response = api.latestExport()
        if (!response.isSuccessful) throw HttpException(response)
        response.body()
    }.map { it?.toExport() }

    override suspend fun requestExport(password: String) =
        caller.call { api.requestExport(ExportRequestDto(password)) }.map { it.toExport() }

    override suspend fun legal() = caller.call { api.legal() }.map { status ->
        LegalStatus(
            pending = if (status.acceptanceRequired) status.pending.map { it.toDocument() } else emptyList(),
            current = status.current.map { it.toDocument() },
        )
    }

    override suspend fun acceptLegal(ids: List<String>) = caller.call { api.acceptLegal(AcceptLegalDto(ids)) }

    override suspend fun reportProblem(category: ProblemCategory, description: String, device: DeviceDetails) = caller.call {
        api.reportProblem(NewProblemDto(category.api, description.trim(), config.versionName, device.model.take(80), device.osVersion.take(40)))
    }.map { }

    override fun problems() = apiPager(caller, Paths.MY_PROBLEMS, api::problems, ProblemDto::toProblem)

    private suspend fun endHere() {
        tokenStore.clear()
        auth.clearLocalData()
    }
}

private fun CurrentLegalDocumentDto.toDocument() = CurrentLegalDocument(id, title, url, summaryOfChanges)

internal fun DataExportDto.toExport() = DataExport(
    status = when (status) {
        "ready" -> ExportStatus.READY
        "failed" -> ExportStatus.FAILED
        "expired" -> ExportStatus.EXPIRED
        else -> ExportStatus.PREPARING
    },
    sizeBytes = sizeBytes,
    requestedAt = instant(createdAt),
    expiresAt = expiresAt?.let(::instant),
    downloadUrl = downloadUrl,
)

internal fun ProblemDto.toProblem() = ProblemReport(
    id = id,
    category = ProblemCategory.of(category),
    description = description,
    status = when (status) {
        "in_progress" -> ProblemStatus.IN_PROGRESS
        "closed" -> ProblemStatus.CLOSED
        else -> ProblemStatus.OPEN
    },
    reply = reply,
    createdAt = instant(createdAt),
)
