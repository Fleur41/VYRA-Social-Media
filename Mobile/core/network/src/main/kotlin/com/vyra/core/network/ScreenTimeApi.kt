package com.vyra.core.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import retrofit2.http.Body
import retrofit2.http.PATCH
import retrofit2.http.POST
import java.lang.reflect.Type

/** [seconds] is the running total for [date], the phone's own date. */
@JsonClass(generateAdapter = true)
data class UsageReportDto(val date: String, val seconds: Int)

@JsonClass(generateAdapter = true)
data class UsageDayDto(val date: String, val seconds: Int)

/** Seven [days], the last one being the reported date. */
@JsonClass(generateAdapter = true)
data class UsageSummaryDto(
    @Json(name = "today_seconds") val todaySeconds: Int,
    @Json(name = "daily_average_seconds") val averageSeconds: Int,
    val days: List<UsageDayDto>,
    @Json(name = "daily_limit_minutes") val dailyLimit: Int?,
    @Json(name = "break_reminder_minutes") val breakReminder: Int?,
)

/** `null` is off, so unlike elsewhere it's sent: see [SendNulls]. */
@JsonClass(generateAdapter = true)
data class TimeLimitsDto(
    @Json(name = "daily_limit_minutes") val dailyLimit: Int?,
    @Json(name = "break_reminder_minutes") val breakReminder: Int?,
)

internal object SendNulls : JsonAdapter.Factory {
    override fun create(type: Type, annotations: Set<Annotation>, moshi: Moshi): JsonAdapter<*>? =
        if (type in WITH_NULLS) moshi.nextAdapter<Any>(this, type, annotations).serializeNulls() else null

    private val WITH_NULLS = setOf<Type>(TimeLimitsDto::class.java, NewOpportunityDto::class.java)
}

interface ScreenTimeApi {
    @POST("api/v1/me/activity/time/")
    suspend fun report(@Body body: UsageReportDto): UsageSummaryDto

    @PATCH("api/v1/me/settings/")
    suspend fun setLimits(@Body body: TimeLimitsDto): TimeLimitsDto
}
