package com.vyra.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeLimitsTest {
    private val moshi = NetworkModule.moshi()

    @Test fun `turning a limit off is sent`() = assertEquals(
        """{"daily_limit_minutes":null,"break_reminder_minutes":20}""",
        moshi.adapter(TimeLimitsDto::class.java).toJson(TimeLimitsDto(null, 20)),
    )

    @Test fun `a date taken off a listing is sent`() {
        val listing = NewOpportunityDto("project", "T", "D", emptyList(), "remote", "", "UTC", null, null, null, false, "", "", "")
        val json = moshi.adapter(NewOpportunityDto::class.java).toJson(listing)
        assertTrue("\"starts_at\":null,\"ends_at\":null,\"apply_by\":null" in json)
    }

    @Test fun `other settings that didn't change still aren't`() = assertEquals(
        """{"review_tags":true}""",
        moshi.adapter(PreferencesDto::class.java).toJson(PreferencesDto(reviewTags = true)),
    )
}
