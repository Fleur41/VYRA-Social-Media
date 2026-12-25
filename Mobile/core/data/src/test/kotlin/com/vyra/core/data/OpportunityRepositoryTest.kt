package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.CommunityRefDto
import com.vyra.core.network.NewOpportunityDto
import com.vyra.core.network.OpportunityApi
import com.vyra.core.network.OpportunityDto
import com.vyra.core.network.OpportunityResponseDto
import com.vyra.core.network.PageDto
import com.vyra.core.network.Paths
import com.vyra.core.network.ProvenanceDto
import com.vyra.core.network.RespondDto
import com.vyra.core.network.SaveOpportunityDto
import com.vyra.core.network.SavedOpportunityDto
import com.vyra.core.network.UserDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

private fun listing(kind: String = "event", zone: String = "Africa/Nairobi", status: String = "open", url: String = "") = OpportunityDto(
    "o1", kind, "Hackathon", "Build things", emptyList(), "in_person", "Nairobi", zone,
    "2026-12-13T06:00:00+03:00", null, null, true, "KES 2,000", url, "", status, "", 3,
    "2026-12-10T09:00:00Z",
    ProvenanceDto(UserDto("u1", "ben", "Ben", null, false), "2025-01-02T00:00:00Z", true, CommunityRefDto("c1", "runners", "Night runners", "public"), "example.com"),
    "VYRA doesn't verify listings.", viewerSaved = false, viewerResponded = false,
)

private class FakeOpportunityApi : OpportunityApi {
    var created: NewOpportunityDto? = null
    val calls = mutableListOf<String>()

    override suspend fun opportunities(path: String) = PageDto(null, listOf(listing())).also { calls += path }
    override suspend fun saved(path: String) = PageDto(null, listOf(SavedOpportunityDto(listing(), remind = true)))
    override suspend fun opportunity(id: String) = listing()
    override suspend fun create(body: NewOpportunityDto) = listing().also { created = body }
    override suspend fun update(id: String, body: NewOpportunityDto) = listing().also { created = body; calls += "update:$id" }
    override suspend fun delete(id: String) = Unit
    override suspend fun close(id: String) = listing(status = "closed").also { calls += "close" }
    override suspend fun reopen(id: String) = listing().also { calls += "reopen" }
    override suspend fun save(id: String, body: SaveOpportunityDto) = listing().also { calls += "save:${body.remind}" }
    override suspend fun unsave(id: String) = listing().also { calls += "unsave" }
    override suspend fun respond(id: String, body: RespondDto) = listing().also { calls += "respond:${body.message}" }
    override suspend fun withdraw(id: String) = listing().also { calls += "withdraw" }
    override suspend fun responses(path: String) = PageDto<OpportunityResponseDto>(null, emptyList())
}

class OpportunityRepositoryTest {
    private val api = FakeOpportunityApi()
    private val repository = DefaultOpportunityRepository(api, ApiCaller(Moshi.Builder().build()))

    @Test fun `a listing keeps its time zone, organizer and community`() {
        val opportunity = listing().toOpportunity()
        assertEquals(OpportunityKind.EVENT, opportunity.kind)
        assertEquals(ZoneId.of("Africa/Nairobi"), opportunity.zone)
        assertEquals(Instant.parse("2026-12-13T03:00:00Z"), opportunity.startsAt)
        assertEquals("ben", opportunity.organizer.username)
        assertEquals("runners", opportunity.communitySlug)
        assertNull(opportunity.link)
        // Kinds and zones the app doesn't know still show.
        assertNull(listing(kind = "something_new").toOpportunity().kind)
        assertEquals(ZoneId.of("UTC"), listing(zone = "Not/AZone").toOpportunity().zone)
    }

    @Test fun `a new listing is sent in its own zone, without what doesn't apply`() = runTest {
        repository.create(
            NewOpportunity(
                kind = OpportunityKind.EVENT, title = " Hackathon ", description = "Build", topics = listOf("tech"), locationType = LocationType.REMOTE,
                locationText = "Nairobi", zone = ZoneId.of("Africa/Nairobi"), startsAt = Instant.parse("2026-12-13T03:00:00Z"),
                endsAt = Instant.parse("2026-12-13T05:00:00Z"), applyBy = null, isPaid = false, compensation = "KES 2,000", link = " https://example.com ", accessibilityNotes = "",
            ),
        )
        val sent = api.created!!
        assertEquals("Hackathon", sent.title)
        assertEquals("", sent.locationText)
        assertEquals("", sent.compensation)
        assertEquals("2026-12-13T06:00:00+03:00", sent.startsAt)
        assertEquals("2026-12-13T08:00:00+03:00", sent.endsAt)
        assertEquals(listOf("tech"), sent.topics)
        assertEquals("Africa/Nairobi", sent.timezone)
        assertEquals("https://example.com", sent.externalUrl)
    }

    @Test fun `saving, answering and closing call the right endpoint`() = runTest {
        repository.save("o1", remind = true)
        repository.unsave("o1")
        repository.respond("o1", " Count me in ")
        repository.withdraw("o1")
        assertEquals(OpportunityStatus.CLOSED, (repository.setOpen("o1", false) as Outcome.Success).data.status)
        repository.setOpen("o1", true)
        assertEquals(listOf("save:true", "unsave", "respond:Count me in", "withdraw", "close", "reopen"), api.calls)
    }

    @Test fun `searching asks for the words and the kind`() {
        assertEquals("api/v1/opportunities/", Paths.opportunities())
        assertEquals("api/v1/opportunities/?q=art+club&kind=event", Paths.opportunities(" art club ", "event"))
    }
}
