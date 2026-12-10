package com.vyra.core.data

import androidx.annotation.Keep
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NewReportDto
import com.vyra.core.network.PeopleApi
import javax.inject.Inject

/** What can be reported. Part of a navigation route, so its name must survive shrinking. */
@Keep
enum class ReportTarget(internal val value: String) {
    POST("post"),
    COMMENT("comment"),
    STORY("story"),
    MESSAGE("message"),
    USER("user"),
    COMMUNITY("community"),
    COMMUNITY_POST("community_post"),
    COMMUNITY_COMMENT("community_comment"),
    OPPORTUNITY("opportunity"),
    LIVE("live"),
    LIVE_COMMENT("live_comment"),
}

enum class ReportReason(internal val value: String) {
    SPAM("spam"),
    HARASSMENT("harassment"),
    HATE("hate"),
    VIOLENCE("violence"),
    NUDITY("nudity"),
    SCAM("scam"),
    IMPERSONATION("impersonation"),
    INTELLECTUAL_PROPERTY("ip"),
    SELF_HARM("self_harm"),
    OTHER("other"),
}

interface SafetyRepository {
    /** [id] is a username for [ReportTarget.USER]. Reporting the same thing twice is harmless. */
    suspend fun report(target: ReportTarget, id: String, reason: ReportReason, details: String): Outcome<Unit>
}

internal class DefaultSafetyRepository @Inject constructor(
    private val api: PeopleApi,
    private val caller: ApiCaller,
) : SafetyRepository {
    override suspend fun report(target: ReportTarget, id: String, reason: ReportReason, details: String) =
        caller.call { api.report(NewReportDto(target.value, id, reason.value, details.trim())) }.map { }
}
