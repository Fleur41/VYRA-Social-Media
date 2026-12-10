package com.vyra.core.data

import androidx.paging.PagingData
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.NewOpportunityDto
import com.vyra.core.network.OpportunityApi
import com.vyra.core.network.OpportunityDto
import com.vyra.core.network.OpportunityResponseDto
import com.vyra.core.network.Paths
import com.vyra.core.network.RespondDto
import com.vyra.core.network.SaveOpportunityDto
import com.vyra.core.network.SavedOpportunityDto
import kotlinx.coroutines.flow.Flow
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** No job listings: VYRA has none of these on purpose. */
enum class OpportunityKind(internal val api: String) {
    COLLABORATION("collaboration"),
    PROJECT("project"),
    LEARNING("learning"),
    EVENT("event"),
    CREATOR_PARTNERSHIP("creator_partnership"),
    VOLUNTEER("volunteer"),
    ;

    /** Events and classes happen at a time, so they need one. */
    val needsStart get() = this == EVENT || this == LEARNING

    internal companion object {
        fun of(value: String) = entries.find { it.api == value }
    }
}

enum class LocationType(internal val api: String) {
    REMOTE("remote"),
    IN_PERSON("in_person"),
    HYBRID("hybrid"),
    ;

    internal companion object {
        fun of(value: String) = entries.find { it.api == value } ?: REMOTE
    }
}

enum class OpportunityStatus(internal val api: String) {
    OPEN("open"),
    CLOSED("closed"),

    /** Held by the scam check; only its organizer sees it. */
    UNDER_REVIEW("under_review"),
    REMOVED("removed"),
    ;

    internal companion object {
        fun of(value: String) = entries.find { it.api == value } ?: CLOSED
    }
}

data class Opportunity(
    val id: String,
    /** `null` for kinds added to the server after this version of the app. */
    val kind: OpportunityKind?,
    val title: String,
    val description: String,
    val topics: List<String>,
    val locationType: LocationType,
    val locationText: String,
    /** The listing's own time zone: its times are shown in it. */
    val zone: ZoneId,
    val startsAt: Instant?,
    val endsAt: Instant?,
    val applyBy: Instant?,
    val isPaid: Boolean,
    val compensation: String,
    val link: String?,
    /** Where the link really goes, shown before opening it. */
    val linkDomain: String?,
    val accessibilityNotes: String,
    val status: OpportunityStatus,
    val removalReason: String,
    val responseCount: Int,
    val organizer: User,
    val organizerSince: Instant,
    val organizerVerified: Boolean,
    val communityName: String?,
    val communitySlug: String?,
    val isSaved: Boolean,
    val hasResponded: Boolean,
    val createdAt: Instant,
) {
    val isOpen get() = status == OpportunityStatus.OPEN
}

data class InterestedPerson(val user: User, val message: String, val at: Instant)

data class NewOpportunity(
    val kind: OpportunityKind,
    val title: String,
    val description: String,
    val locationType: LocationType,
    val locationText: String,
    val zone: ZoneId,
    val startsAt: Instant?,
    val applyBy: Instant?,
    val isPaid: Boolean,
    val compensation: String,
    val link: String,
    val accessibilityNotes: String,
)

interface OpportunityRepository {
    /** Open listings that haven't finished. */
    fun discover(query: String, kind: OpportunityKind?): Flow<PagingData<Opportunity>>

    /** The person's own listings, in every state. */
    fun mine(): Flow<PagingData<Opportunity>>
    fun saved(): Flow<PagingData<Opportunity>>
    suspend fun opportunity(id: String): Outcome<Opportunity>

    /** A listing that looks like a scam waits for review before others see it. */
    suspend fun create(listing: NewOpportunity): Outcome<Opportunity>
    suspend fun delete(id: String): Outcome<Unit>
    suspend fun setOpen(id: String, open: Boolean): Outcome<Opportunity>

    /** [remind] pushes a reminder before the deadline or start. */
    suspend fun save(id: String, remind: Boolean): Outcome<Opportunity>
    suspend fun unsave(id: String): Outcome<Opportunity>

    /** Tells the organizer, and only them, with an optional note. */
    suspend fun respond(id: String, message: String): Outcome<Opportunity>
    suspend fun withdraw(id: String): Outcome<Opportunity>

    /** The organizer's: who is interested. */
    fun interested(id: String): Flow<PagingData<InterestedPerson>>
}

internal class DefaultOpportunityRepository @Inject constructor(
    private val api: OpportunityApi,
    private val caller: ApiCaller,
) : OpportunityRepository {

    override fun discover(query: String, kind: OpportunityKind?) =
        apiPager(caller, Paths.opportunities(query, kind?.api), api::opportunities, OpportunityDto::toOpportunity)

    override fun mine() = apiPager(caller, Paths.MY_OPPORTUNITIES, api::opportunities, OpportunityDto::toOpportunity)

    override fun saved() = apiPager(caller, Paths.SAVED_OPPORTUNITIES, api::saved) { saved: SavedOpportunityDto ->
        saved.opportunity.toOpportunity().copy(isSaved = true)
    }

    override suspend fun opportunity(id: String) = caller.call { api.opportunity(id) }.map { it.toOpportunity() }

    override suspend fun create(listing: NewOpportunity) = caller.call {
        api.create(
            NewOpportunityDto(
                kind = listing.kind.api,
                title = listing.title.trim(),
                description = listing.description.trim(),
                topics = emptyList(),
                locationType = listing.locationType.api,
                locationText = if (listing.locationType == LocationType.REMOTE) "" else listing.locationText.trim(),
                timezone = listing.zone.id,
                startsAt = listing.startsAt?.let { iso(it, listing.zone) },
                applyBy = listing.applyBy?.let { iso(it, listing.zone) },
                isPaid = listing.isPaid,
                compensation = if (listing.isPaid) listing.compensation.trim() else "",
                externalUrl = listing.link.trim(),
                accessibilityNotes = listing.accessibilityNotes.trim(),
            ),
        )
    }.map { it.toOpportunity() }

    override suspend fun delete(id: String) = caller.call { api.delete(id) }

    override suspend fun setOpen(id: String, open: Boolean) =
        caller.call { if (open) api.reopen(id) else api.close(id) }.map { it.toOpportunity() }

    override suspend fun save(id: String, remind: Boolean) =
        caller.call { api.save(id, SaveOpportunityDto(remind)) }.map { it.toOpportunity() }

    override suspend fun unsave(id: String) = caller.call { api.unsave(id) }.map { it.toOpportunity() }

    override suspend fun respond(id: String, message: String) =
        caller.call { api.respond(id, RespondDto(message.trim())) }.map { it.toOpportunity() }

    override suspend fun withdraw(id: String) = caller.call { api.withdraw(id) }.map { it.toOpportunity() }

    override fun interested(id: String) =
        apiPager(caller, Paths.opportunityResponses(id), api::responses) { response: OpportunityResponseDto ->
            InterestedPerson(response.user.toUser(), response.message, instant(response.createdAt))
        }
}

private fun iso(time: Instant, zone: ZoneId): String = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(time.atZone(zone))

private fun zoneOf(id: String): ZoneId = try {
    ZoneId.of(id)
} catch (_: DateTimeException) {
    ZoneId.of("UTC")
}

internal fun OpportunityDto.toOpportunity() = Opportunity(
    id = id,
    kind = OpportunityKind.of(kind),
    title = title,
    description = description,
    topics = topics,
    locationType = LocationType.of(locationType),
    locationText = locationText,
    zone = zoneOf(timezone),
    startsAt = startsAt?.let(::instant),
    endsAt = endsAt?.let(::instant),
    applyBy = applyBy?.let(::instant),
    isPaid = isPaid,
    compensation = compensation,
    link = externalUrl.ifBlank { null },
    linkDomain = provenance.externalDomain,
    accessibilityNotes = accessibilityNotes,
    status = OpportunityStatus.of(status),
    removalReason = removalReason,
    responseCount = responseCount,
    organizer = provenance.organizer.toUser(),
    organizerSince = instant(provenance.organizerJoinedAt),
    organizerVerified = provenance.organizerVerified,
    communityName = provenance.community?.name,
    communitySlug = provenance.community?.slug,
    isSaved = viewerSaved,
    hasResponded = viewerResponded,
    createdAt = instant(createdAt),
)
