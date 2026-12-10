package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.AuriActionDto
import com.vyra.core.network.AuriApi
import com.vyra.core.network.AuriContextDto
import com.vyra.core.network.AuriDraftConfirmer
import com.vyra.core.network.AuriDraftEditDto
import com.vyra.core.network.AuriFeedbackDto
import com.vyra.core.network.AuriMessageDto
import com.vyra.core.network.AuriSendDto
import com.vyra.core.network.AuriSessionDto
import com.vyra.core.network.AuriSettingsDto
import com.vyra.core.network.AuriStatusDto
import com.vyra.core.network.AuriStream
import com.vyra.core.network.AuriStreamEvent
import com.vyra.core.network.AuriTurnDto
import com.vyra.core.network.AuriUsageDto
import com.vyra.core.network.EnrollmentDto
import com.vyra.core.network.MissionApi
import com.vyra.core.network.MissionDto
import com.vyra.core.network.MissionSuggestionsDto
import com.vyra.core.network.MissionSummaryDto
import com.vyra.core.network.NewAuriSessionDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.PointsDto
import com.vyra.core.network.RemindersDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

private fun action(kind: String, status: String = "proposed", payload: Map<String, Any?> = emptyMap(), result: Map<String, Any?> = emptyMap(), error: String = "") =
    AuriActionDto("a1", kind, "Label from the server", payload, status, result, error, "2026-12-10T10:00:00Z")

private fun reply(vararg actions: AuriActionDto) =
    AuriMessageDto("r1", "assistant", "Done", "complete", "", actions.toList(), "2026-12-10T09:00:00Z")

private const val FAILED_DRAFT =
    """{"id": "a1", "kind": "follow_user", "kind_label": "Follow an account", "payload": {"username": "ben"}, """ +
        """"status": "failed", "result": {}, "error": "You can't follow this account.", "expires_at": "2026-12-10T10:00:00Z"}"""

private class FakeAuriApi : AuriApi {
    var confirm: () -> Response<AuriActionDto> = { Response.success(action("follow_user", "confirmed", result = mapOf("username" to "ben"))) }
    val edits = mutableListOf<AuriDraftEditDto>()

    override suspend fun status() = AuriStatusDto(
        available = true, enabledForYou = true, ageRestricted = false, provider = "fake", model = "m",
        usage = AuriUsageDto(48, 50, "2026-12-11T00:00:00Z"), saveHistory = true, personalizationEnabled = false,
    )
    override suspend fun context() = AuriContextDto("", emptyList())
    override suspend fun sessions(path: String) = PageDto(null, listOf(AuriSessionDto("s1", "", null, "2026-12-10T09:00:00Z")))
    override suspend fun newSession(body: NewAuriSessionDto): AuriSessionDto = error("unused")
    override suspend fun deleteSession(id: String) = Unit
    override suspend fun deleteHistory() = Unit
    override suspend fun messages(path: String): PageDto<AuriMessageDto> = error("unused")
    override suspend fun send(sessionId: String, body: AuriSendDto): AuriTurnDto = error("unused")
    override suspend fun retry(messageId: String): AuriTurnDto = error("unused")
    override suspend fun feedback(messageId: String, body: AuriFeedbackDto) = Unit
    override suspend fun editAction(id: String, body: AuriDraftEditDto): AuriActionDto {
        edits += body
        return action("create_post", payload = mapOf("caption" to body.caption))
    }
    override suspend fun confirmAction(id: String) = confirm()
    override suspend fun cancelAction(id: String) = action("follow_user", "cancelled")
    override suspend fun settings() = AuriSettingsDto(true, false, true)
    override suspend fun updateSettings(body: AuriSettingsDto) = body
}

private class FakeStream(private val events: List<AuriStreamEvent>) : AuriStream {
    override fun send(sessionId: String, text: String): Flow<AuriStreamEvent> = flowOf(*events.toTypedArray())
}

class AuriRepositoryTest {
    private val moshi = Moshi.Builder().build()
    private val api = FakeAuriApi()

    private fun repository(stream: AuriStream = FakeStream(emptyList())) =
        DefaultAuriRepository(api, stream, AuriDraftConfirmer(api, moshi), ApiCaller(moshi))

    @Test fun `status says how many requests are left and whether replies are only a demo`() = runTest {
        val status = (repository().status() as Outcome.Success).data
        assertEquals(2 to 50, status.requestsLeft to status.requestsLimit)
        assertTrue(status.isDemo)
    }

    @Test fun `a draft knows what it's about and what to open once done`() {
        val mission = action("join_mission", "confirmed", mapOf("slug" to "edit", "title" to "Learn editing"), mapOf("enrollment_id" to "e1")).toDraft()
        assertEquals("Learn editing", mission.subject)
        assertEquals(Destination.Mission("e1"), mission.opens)

        val post = action("create_post", payload = mapOf("caption" to "Sunset", "visibility" to "public")).toDraft()
        assertEquals("Sunset", post.text)
        assertTrue(post.canEdit)
        assertNull(post.opens) // nothing to open before it's done

        val follow = action("follow_user", payload = mapOf("username" to "ben")).toDraft()
        assertFalse(follow.canEdit)
        assertEquals("ben", follow.username)

        val community = action("join_community", payload = mapOf("slug" to "photo", "name" to "Street photo")).toDraft()
        assertEquals("Street photo", community.subject)
    }

    @Test fun `a kind this version doesn't know shows the server's label and can't be edited`() {
        val draft = action("book_a_table", payload = mapOf("body" to "x")).toDraft()
        assertNull(draft.kind)
        assertEquals("Label from the server", draft.label)
        assertFalse(draft.canEdit)
    }

    @Test fun `a draft that couldn't be done comes back failed, with the reason`() = runTest {
        api.confirm = { Response.error(400, FAILED_DRAFT.toResponseBody("application/json".toMediaType())) }
        val draft = (repository().confirm("a1") as Outcome.Success).data
        assertEquals(AuriDraftStatus.FAILED, draft.status)
        assertEquals("You can't follow this account.", draft.error)
    }

    @Test fun `a draft that is no longer waiting is the API's error`() = runTest {
        api.confirm = {
            Response.error(409, """{"error": {"code": "conflict", "message": "This draft is confirmed."}}""".toResponseBody())
        }
        val failed = repository().confirm("a1") as Outcome.Failure
        assertEquals("This draft is confirmed.", (failed.error as AppError.Api).message)
    }

    @Test fun `editing sends the field the kind uses`() = runTest {
        val draft = action("create_post", payload = mapOf("caption" to "old")).toDraft()
        val edited = (repository().editDraft(draft, "new") as Outcome.Success).data
        assertEquals(listOf(AuriDraftEditDto(caption = "new")), api.edits)
        assertEquals("new", edited.text)
    }

    @Test fun `streamed events become the app's own`() = runTest {
        val events = repository(
            FakeStream(
                listOf(
                    AuriStreamEvent.Text("Hi"),
                    AuriStreamEvent.Draft(action("follow_user", payload = mapOf("username" to "ben"))),
                    AuriStreamEvent.Done("q1", reply()),
                ),
            ),
        ).send("s1", "hello").toList()
        assertEquals(AuriReplyEvent.Text("Hi"), events[0])
        assertEquals("ben", (events[1] as AuriReplyEvent.Draft).draft.username)
        val done = events[2] as AuriReplyEvent.Done
        assertEquals("q1" to "Done", done.questionId to done.reply.text)
    }
}

private class FakeMissionApi : MissionApi {
    var enrollments = listOf(PageDto("https://x/api/v1/me/missions/?cursor=2", listOf(enrolled("e1"))), PageDto(null, listOf(enrolled("e2"))))
    val paths = mutableListOf<String>()

    override suspend fun missions(): List<MissionSummaryDto> = emptyList()
    override suspend fun suggested(): MissionSuggestionsDto = error("unused")
    override suspend fun mission(slug: String): MissionDto = error("unused")
    override suspend fun join(slug: String) = enrolled("e3")
    override suspend fun enrollments(path: String): PageDto<EnrollmentDto> {
        paths += path
        return enrollments[paths.size - 1]
    }
    override suspend fun enrollment(id: String) = enrolled(id)
    override suspend fun setReminders(id: String, body: RemindersDto) = enrolled(id, reminders = body.remindersEnabled)
    override suspend fun change(id: String, change: String) = enrolled(id, status = if (change == "pause") "paused" else "active")
    override suspend fun completeStep(id: String, stepId: Int) = enrolled(id)
    override suspend fun points() = PointsDto(220)
}

private fun enrolled(id: String, status: String = "active", reminders: Boolean = false) = EnrollmentDto(
    id = id,
    mission = MissionSummaryDto("m-$id", "Mission $id", "", "learn", 7, "Badge", 100, 0),
    status = status,
    percentComplete = 0,
    progress = emptyList(),
    dueAt = "2026-12-17T09:00:00Z",
    isOverdue = false,
    completedAt = null,
    remindersEnabled = reminders,
)

class MissionRepositoryTest {
    private val api = FakeMissionApi()
    private val missions = DefaultMissionRepository(api, ApiCaller(Moshi.Builder().build()))

    @Test fun `every page of someone's missions loads, from our own server only`() = runTest {
        missions.refreshMine()
        assertEquals(listOf("e1", "e2"), missions.mine.value.map { it.id })
        assertEquals(listOf("api/v1/me/missions/", "/api/v1/me/missions/?cursor=2"), api.paths)
    }

    @Test fun `a change shows in the list at once, and a new mission goes first`() = runTest {
        missions.refreshMine()
        missions.change("e2", EnrollmentChange.PAUSE)
        assertEquals(EnrollmentStatus.PAUSED, missions.mine.value.first { it.id == "e2" }.status)
        missions.join("anything")
        assertEquals(listOf("e3", "e1", "e2"), missions.mine.value.map { it.id })
        missions.clear()
        assertTrue(missions.mine.value.isEmpty())
    }
}
