package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Url
import java.io.IOException
import javax.inject.Inject

@JsonClass(generateAdapter = true)
data class AuriUsageDto(
    @Json(name = "requests_used") val requestsUsed: Int,
    @Json(name = "requests_limit") val requestsLimit: Int,
    @Json(name = "resets_at") val resetsAt: String,
)

@JsonClass(generateAdapter = true)
data class AuriStatusDto(
    /** False when the server has no AI configured. */
    val available: Boolean,
    @Json(name = "enabled_for_you") val enabledForYou: Boolean,
    @Json(name = "age_restricted") val ageRestricted: Boolean,
    val provider: String?,
    val model: String?,
    val usage: AuriUsageDto,
    @Json(name = "save_history") val saveHistory: Boolean,
    @Json(name = "personalization_enabled") val personalizationEnabled: Boolean,
)

@JsonClass(generateAdapter = true)
data class AuriContextDto(val context: String, @Json(name = "never_used") val neverUsed: List<String>)

@JsonClass(generateAdapter = true)
data class AuriSessionDto(
    val id: String,
    val title: String,
    @Json(name = "last_message_at") val lastMessageAt: String?,
    @Json(name = "created_at") val createdAt: String,
)

/** A draft AURI prepared. Nothing happens until its owner confirms it. */
@JsonClass(generateAdapter = true)
data class AuriActionDto(
    val id: String,
    val kind: String,
    /** English, for kinds this version of the app doesn't know. */
    @Json(name = "kind_label") val kindLabel: String,
    val payload: Map<String, Any?>,
    val status: String,
    val result: Map<String, Any?>,
    val error: String,
    @Json(name = "expires_at") val expiresAt: String,
)

@JsonClass(generateAdapter = true)
data class AuriMessageDto(
    val id: String,
    val role: String,
    val content: String,
    val status: String,
    val feedback: String,
    val actions: List<AuriActionDto>,
    @Json(name = "created_at") val createdAt: String,
)

@JsonClass(generateAdapter = true)
data class AuriTurnDto(
    @Json(name = "user_message") val userMessage: AuriMessageDto,
    @Json(name = "assistant_message") val assistantMessage: AuriMessageDto,
)

@JsonClass(generateAdapter = true)
data class AuriSendDto(val content: String)

@JsonClass(generateAdapter = true)
data class NewAuriSessionDto(val title: String = "")

@JsonClass(generateAdapter = true)
data class AuriFeedbackDto(val rating: String, val note: String = "")

/** Only the fields that changed are sent. */
@JsonClass(generateAdapter = true)
data class AuriDraftEditDto(val caption: String? = null, val body: String? = null, val message: String? = null)

/** The AURI part of the account's settings. */
@JsonClass(generateAdapter = true)
data class AuriSettingsDto(
    @Json(name = "auri_enabled") val auriEnabled: Boolean? = null,
    @Json(name = "auri_save_history") val saveHistory: Boolean? = null,
    @Json(name = "personalization_enabled") val personalizationEnabled: Boolean? = null,
)

interface AuriApi {
    @GET("api/v1/auri/status/")
    suspend fun status(): AuriStatusDto

    @GET("api/v1/auri/context/")
    suspend fun context(): AuriContextDto

    @GET
    suspend fun sessions(@Url path: String): PageDto<AuriSessionDto>

    @POST("api/v1/auri/sessions/")
    suspend fun newSession(@Body body: NewAuriSessionDto): AuriSessionDto

    @DELETE("api/v1/auri/sessions/{id}/")
    suspend fun deleteSession(@Path("id") id: String)

    @DELETE("api/v1/auri/history/")
    suspend fun deleteHistory()

    /** Newest first. */
    @GET
    suspend fun messages(@Url path: String): PageDto<AuriMessageDto>

    /** Without streaming, for when the stream can't be used. */
    @POST("api/v1/auri/sessions/{id}/messages/")
    suspend fun send(@Path("id") sessionId: String, @Body body: AuriSendDto): AuriTurnDto

    /** Writes the latest reply again. */
    @POST("api/v1/auri/messages/{id}/retry/")
    suspend fun retry(@Path("id") messageId: String): AuriTurnDto

    @POST("api/v1/auri/messages/{id}/feedback/")
    suspend fun feedback(@Path("id") messageId: String, @Body body: AuriFeedbackDto)

    @PATCH("api/v1/auri/actions/{id}/")
    suspend fun editAction(@Path("id") id: String, @Body body: AuriDraftEditDto): AuriActionDto

    /** Use [AuriDraftConfirmer], which understands a draft that couldn't be done. */
    @POST("api/v1/auri/actions/{id}/confirm/")
    suspend fun confirmAction(@Path("id") id: String): Response<AuriActionDto>

    @POST("api/v1/auri/actions/{id}/cancel/")
    suspend fun cancelAction(@Path("id") id: String): AuriActionDto

    @GET("api/v1/me/settings/")
    suspend fun settings(): AuriSettingsDto

    @PATCH("api/v1/me/settings/")
    suspend fun updateSettings(@Body body: AuriSettingsDto): AuriSettingsDto
}

/**
 * A draft that couldn't be done comes back with the API's error status, as the draft marked failed with
 * the reason. Other refusals (already done, expired) throw like any other call.
 */
class AuriDraftConfirmer @Inject constructor(private val api: AuriApi, moshi: Moshi) {
    private val draft = moshi.adapter(AuriActionDto::class.java)

    suspend fun confirm(id: String): AuriActionDto {
        val response = api.confirmAction(id)
        response.body()?.let { return it }
        val text = response.errorBody()?.string().orEmpty()
        val failed = try {
            draft.fromJson(text)
        } catch (_: JsonDataException) {
            null
        } catch (_: IOException) {
            null
        }
        return failed ?: throw HttpException(Response.error<Any>(response.code(), text.toResponseBody(JSON)))
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

@JsonClass(generateAdapter = true)
data class MissionResourceDto(val title: String, val url: String)

@JsonClass(generateAdapter = true)
data class MissionStepDto(
    val id: Int,
    val position: Int,
    val title: String,
    val description: String,
    val kind: String,
    @Json(name = "target_count") val targetCount: Int,
    val resources: List<MissionResourceDto>,
    @Json(name = "completes_automatically") val completesAutomatically: Boolean,
)

@JsonClass(generateAdapter = true)
data class MissionSummaryDto(
    val slug: String,
    val title: String,
    val summary: String,
    val category: String,
    @Json(name = "duration_days") val durationDays: Int,
    @Json(name = "reward_badge") val rewardBadge: String,
    @Json(name = "reward_points") val rewardPoints: Int,
    @Json(name = "step_count") val stepCount: Int,
    @Json(name = "matched_interests") val matchedInterests: List<String>? = null,
)

@JsonClass(generateAdapter = true)
data class MissionDto(
    val slug: String,
    val title: String,
    val summary: String,
    val goal: String,
    val category: String,
    @Json(name = "duration_days") val durationDays: Int,
    @Json(name = "reward_badge") val rewardBadge: String,
    @Json(name = "reward_points") val rewardPoints: Int,
    val steps: List<MissionStepDto>,
)

@JsonClass(generateAdapter = true)
data class MissionSuggestionsDto(
    val personalized: Boolean,
    val explanation: String,
    val results: List<MissionSummaryDto>,
)

@JsonClass(generateAdapter = true)
data class StepProgressDto(
    val step: MissionStepDto,
    val count: Int,
    @Json(name = "completed_at") val completedAt: String?,
)

@JsonClass(generateAdapter = true)
data class EnrollmentDto(
    val id: String,
    val mission: MissionSummaryDto,
    val status: String,
    @Json(name = "percent_complete") val percentComplete: Int,
    val progress: List<StepProgressDto>,
    @Json(name = "due_at") val dueAt: String,
    @Json(name = "is_overdue") val isOverdue: Boolean,
    @Json(name = "completed_at") val completedAt: String?,
    @Json(name = "reminders_enabled") val remindersEnabled: Boolean,
)

@JsonClass(generateAdapter = true)
data class RemindersDto(@Json(name = "reminders_enabled") val remindersEnabled: Boolean)

@JsonClass(generateAdapter = true)
data class PointsDto(val total: Int)

interface MissionApi {
    @GET("api/v1/missions/")
    suspend fun missions(): List<MissionSummaryDto>

    @GET("api/v1/missions/suggested/")
    suspend fun suggested(): MissionSuggestionsDto

    @GET("api/v1/missions/{slug}/")
    suspend fun mission(@Path("slug") slug: String): MissionDto

    @POST("api/v1/missions/{slug}/join/")
    suspend fun join(@Path("slug") slug: String): EnrollmentDto

    @GET
    suspend fun enrollments(@Url path: String): PageDto<EnrollmentDto>

    @GET("api/v1/me/missions/{id}/")
    suspend fun enrollment(@Path("id") id: String): EnrollmentDto

    @PATCH("api/v1/me/missions/{id}/")
    suspend fun setReminders(@Path("id") id: String, @Body body: RemindersDto): EnrollmentDto

    /** [change] is pause, resume or cancel. */
    @POST("api/v1/me/missions/{id}/{change}/")
    suspend fun change(@Path("id") id: String, @Path("change") change: String): EnrollmentDto

    @POST("api/v1/me/missions/{id}/steps/{step}/complete/")
    suspend fun completeStep(@Path("id") id: String, @Path("step") stepId: Int): EnrollmentDto

    @GET("api/v1/me/points/")
    suspend fun points(): PointsDto
}
