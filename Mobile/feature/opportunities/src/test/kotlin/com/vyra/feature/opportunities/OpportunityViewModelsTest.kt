package com.vyra.feature.opportunities

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.InterestedPerson
import com.vyra.core.data.LocationType
import com.vyra.core.data.NewOpportunity
import com.vyra.core.data.Opportunity
import com.vyra.core.data.OpportunityKind
import com.vyra.core.data.OpportunityRepository
import com.vyra.core.data.OpportunityStatus
import com.vyra.core.data.ProfileChanges
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private fun listingOf(saved: Boolean = false, responded: Boolean = false) = Opportunity(
    "o1", OpportunityKind.EVENT, "Hackathon", "Build", emptyList(), LocationType.REMOTE, "", ZoneId.of("UTC"),
    null, null, null, false, "", null, null, "", OpportunityStatus.OPEN, "", 0,
    User("u1", "ben", "Ben", null, false), Instant.EPOCH, false, null, null, saved, false, responded, Instant.EPOCH,
)

private class FakeOpportunities : OpportunityRepository {
    var created: NewOpportunity? = null
    var respond: Outcome<Opportunity> = Outcome.Success(listingOf(responded = true))
    val kinds = mutableListOf<OpportunityKind?>()

    override fun discover(query: String, kind: OpportunityKind?): Flow<PagingData<Opportunity>> =
        flowOf(PagingData.empty<Opportunity>()).also { kinds += kind }
    override fun mine(): Flow<PagingData<Opportunity>> = flowOf(PagingData.empty())
    override fun saved(): Flow<PagingData<Opportunity>> = flowOf(PagingData.empty())
    var current: Outcome<Opportunity> = Outcome.Success(listingOf())
    override suspend fun opportunity(id: String) = current
    override suspend fun create(listing: NewOpportunity): Outcome<Opportunity> = Outcome.Success(listingOf()).also { created = listing }
    override suspend fun update(id: String, listing: NewOpportunity): Outcome<Opportunity> = Outcome.Success(listingOf()).also { created = listing }
    override suspend fun delete(id: String) = Outcome.Success(Unit)
    override suspend fun setOpen(id: String, open: Boolean): Outcome<Opportunity> = Outcome.Success(listingOf())
    override suspend fun save(id: String, remind: Boolean): Outcome<Opportunity> = Outcome.Success(listingOf(saved = true))
    override suspend fun unsave(id: String): Outcome<Opportunity> = Outcome.Success(listingOf())
    override suspend fun respond(id: String, message: String) = respond
    override suspend fun withdraw(id: String): Outcome<Opportunity> = Outcome.Success(listingOf())
    override fun interested(id: String): Flow<PagingData<InterestedPerson>> = flowOf(PagingData.empty())
}

private object NoAccount : AccountRepository {
    override val account: Flow<Account?> = flowOf(null)
    override suspend fun refresh() = Outcome.Success(Unit)
    override suspend fun update(changes: ProfileChanges) = Outcome.Success(Unit)
    override suspend fun setPhoto(jpeg: ByteArray) = Outcome.Success(Unit)
    override suspend fun removePhoto() = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class OpportunityViewModelsTest {
    private val opportunities = FakeOpportunities()
    private val nairobi = Clock.fixed(Instant.parse("2026-12-10T09:00:00Z"), ZoneId.of("Africa/Nairobi"))

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a listing needs what the server would ask for`() {
        val vm = NewOpportunityViewModel(null, opportunities, nairobi)
        assertEquals(NewOpportunityState.Missing.KIND, vm.state.value.missing)
        vm.onKind(OpportunityKind.EVENT)
        vm.onTitle("Hackathon")
        vm.onDescription("Build things")
        assertEquals(NewOpportunityState.Missing.START, vm.state.value.missing)
        vm.onStartDate(LocalDate.of(2026, 12, 13))
        assertEquals(NewOpportunityState.Missing.START_TIME, vm.state.value.missing)
        vm.onStartTime(LocalTime.of(6, 0))
        vm.onLocationType(LocationType.IN_PERSON)
        assertEquals(NewOpportunityState.Missing.PLACE, vm.state.value.missing)
        vm.onLocationText("Nairobi")
        vm.onLink("http://example.com")
        assertEquals(NewOpportunityState.Missing.HTTPS, vm.state.value.missing)
        vm.onLink("https://example.com")
        assertTrue(vm.state.value.canSave)
    }

    @Test fun `times are the organizer's own, and the deadline is the end of that day`() = runTest {
        val vm = NewOpportunityViewModel(null, opportunities, nairobi)
        vm.onKind(OpportunityKind.EVENT)
        vm.onTitle("Hackathon")
        vm.onDescription("Build things")
        vm.onStartDate(LocalDate.of(2026, 12, 13))
        vm.onStartTime(LocalTime.of(6, 0))
        vm.onApplyBy(LocalDate.of(2026, 12, 12))
        vm.save()
        val sent = opportunities.created!!
        assertEquals(Instant.parse("2026-12-13T03:00:00Z"), sent.startsAt)
        assertEquals(Instant.parse("2026-12-12T20:59:00Z"), sent.applyBy)
        assertEquals(ZoneId.of("Africa/Nairobi"), sent.zone)
        assertEquals("o1", vm.state.value.saved)
    }

    @Test fun `an end needs a time after the start, and goes with it`() {
        val vm = NewOpportunityViewModel(null, opportunities, nairobi)
        vm.onKind(OpportunityKind.PROJECT)
        vm.onTitle("Hackathon")
        vm.onDescription("Build things")
        vm.onStartDate(LocalDate.of(2026, 12, 13))
        vm.onStartTime(LocalTime.of(9, 0))
        vm.onEndDate(LocalDate.of(2026, 12, 13))
        assertEquals(NewOpportunityState.Missing.END_TIME, vm.state.value.missing)
        vm.onEndTime(LocalTime.of(8, 0))
        assertEquals(NewOpportunityState.Missing.END_BEFORE_START, vm.state.value.missing)
        vm.onEndTime(LocalTime.of(11, 0))
        assertTrue(vm.state.value.canSave)
        vm.onTopics("a b c d e f")
        assertEquals(NewOpportunityState.Missing.TOPICS, vm.state.value.missing)
        vm.onStartDate(null)
        assertNull(vm.state.value.endDate)
        assertNull(vm.state.value.endTime)
    }

    @Test fun `editing keeps the zone, and dates that weren't touched`() = runTest {
        val tokyo = ZoneId.of("Asia/Tokyo")
        val start = Instant.parse("2026-12-20T01:30:15Z")
        val deadline = Instant.parse("2026-12-18T08:00:00Z")
        opportunities.current = Outcome.Success(listingOf().copy(zone = tokyo, startsAt = start, applyBy = deadline, topics = listOf("tech")))
        val vm = NewOpportunityViewModel("o1", opportunities, nairobi)
        assertEquals(LocalTime.of(10, 30), vm.state.value.startTime)
        assertFalse(vm.state.value.canSave)
        vm.onTitle("Hackathon 2")
        vm.save()
        val sent = opportunities.created!!
        assertEquals(tokyo, sent.zone)
        assertEquals(start, sent.startsAt)
        assertEquals(deadline, sent.applyBy)
        assertEquals(listOf("tech"), sent.topics)
        assertEquals("o1", vm.state.value.saved)
        vm.onStartTime(LocalTime.of(11, 0))
        assertEquals(Instant.parse("2026-12-20T02:00:00Z"), vm.state.value.startsAt)
        vm.onApplyBy(LocalDate.of(2026, 12, 19))
        assertEquals(Instant.parse("2026-12-19T14:59:00Z"), vm.state.value.applyByAt)
    }

    @Test fun `a listing that didn't load can be tried again`() = runTest {
        opportunities.current = Outcome.Failure(AppError.Offline)
        val vm = NewOpportunityViewModel("o1", opportunities, nairobi)
        assertEquals(AppError.Offline, vm.state.value.loadError)
        opportunities.current = Outcome.Success(listingOf())
        vm.load()
        assertEquals("Hackathon", vm.state.value.title)
        assertNull(vm.state.value.loadError)
    }

    @Test fun `clearing the start date clears its time too`() {
        val vm = NewOpportunityViewModel(null, opportunities, nairobi)
        vm.onStartDate(LocalDate.of(2026, 12, 13))
        vm.onStartTime(LocalTime.of(6, 0))
        vm.onStartDate(null)
        assertNull(vm.state.value.startTime)
    }

    @Test fun `choosing a kind again shows every kind`() = runTest {
        val vm = OpportunitiesViewModel(opportunities)
        vm.onKind(OpportunityKind.EVENT)
        assertEquals(OpportunityKind.EVENT, vm.kind.value)
        vm.onKind(OpportunityKind.EVENT)
        assertNull(vm.kind.value)
    }

    @Test fun `answering and saving update the listing, and failures say why`() = runTest {
        val vm = OpportunityViewModel("o1", opportunities, NoAccount)
        vm.save(remind = true)
        assertTrue(vm.state.value.opportunity!!.isSaved)
        vm.respond("Count me in")
        assertTrue(vm.state.value.opportunity!!.hasResponded)
        opportunities.respond = Outcome.Failure(AppError.Offline)
        vm.respond("Again")
        assertEquals(AppError.Offline, vm.state.value.error)
        assertFalse(vm.state.value.busy)
    }

    @Test fun `deleting closes the listing`() = runTest {
        val vm = OpportunityViewModel("o1", opportunities, NoAccount)
        vm.delete()
        assertTrue(vm.state.value.gone)
    }
}
