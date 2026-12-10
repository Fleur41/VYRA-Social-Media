package com.vyra.feature.missions

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Enrollment
import com.vyra.core.data.EnrollmentChange
import com.vyra.core.data.EnrollmentStatus
import com.vyra.core.data.Mission
import com.vyra.core.data.MissionRepository
import com.vyra.core.data.MissionSuggestions
import com.vyra.core.data.MissionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Instant

private fun summary(slug: String) = MissionSummary(slug, "Title $slug", "", null, 7, "Badge", 100, 2)

private fun enrolled(id: String, slug: String, status: EnrollmentStatus = EnrollmentStatus.ACTIVE) =
    Enrollment(id, summary(slug), status, 0, emptyList(), Instant.EPOCH, isOverdue = false, remindersEnabled = false)

private class FakeMissions : MissionRepository {
    override val mine = MutableStateFlow(listOf(enrolled("old", "editing", EnrollmentStatus.CANCELLED)))
    var join: Outcome<Enrollment> = Outcome.Success(enrolled("e1", "reel"))
    val changes = mutableListOf<EnrollmentChange>()

    override suspend fun refreshMine() = Outcome.Success(Unit)
    override suspend fun catalog() = Outcome.Success(listOf(summary("reel"), summary("editing"), summary("language")))
    override suspend fun suggested() = Outcome.Success(MissionSuggestions(false, "", listOf(summary("reel"))))
    override suspend fun mission(slug: String) = Outcome.Success(Mission(summary(slug), "Goal", emptyList()))
    override suspend fun join(slug: String) = join.also { result ->
        (result as? Outcome.Success)?.let { mine.value = listOf(it.data) + mine.value }
    }
    override suspend fun enrollment(id: String) = Outcome.Success(mine.value.first { it.id == id })
    override suspend fun completeStep(enrollmentId: String, stepId: Int) = enrollment(enrollmentId)
    override suspend fun change(enrollmentId: String, change: EnrollmentChange) = enrollment(enrollmentId).also { changes += change }
    override suspend fun setReminders(enrollmentId: String, enabled: Boolean) = enrollment(enrollmentId)
    override suspend fun points() = Outcome.Success(220)
    override fun clear() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class MissionViewModelsTest {
    private val missions = FakeMissions()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `suggested missions aren't listed twice`() {
        val state = MissionsViewModel(missions).state.value
        assertEquals(listOf("reel"), state.suggestions!!.missions.map { it.slug })
        assertEquals(listOf("editing", "language"), state.more.map { it.slug })
        assertEquals(220, state.points)
    }

    @Test fun `starting a mission opens it, and then it shows as ongoing`() = runTest {
        val vm = MissionViewModel("reel", missions)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ongoing.collect {} }
        assertNull(vm.ongoing.value)
        vm.join()
        assertEquals("e1", vm.state.value.started)
        assertEquals("e1", vm.ongoing.value?.id)
    }

    @Test fun `a stopped mission can be started again`() = runTest {
        val vm = MissionViewModel("editing", missions)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ongoing.collect {} }
        assertNull(vm.ongoing.value)
    }

    @Test fun `a mission that can't start says why`() {
        missions.join = Outcome.Failure(AppError.Api(400, "validation_error", "You're already on this mission."))
        val vm = MissionViewModel("reel", missions)
        vm.join()
        assertEquals("You're already on this mission.", (vm.state.value.joinError as AppError.Api).message)
        assertNull(vm.state.value.started)
    }

    @Test fun `pausing goes to the server`() {
        missions.mine.value = listOf(enrolled("e1", "reel"))
        EnrollmentViewModel("e1", missions).change(EnrollmentChange.PAUSE)
        assertEquals(listOf(EnrollmentChange.PAUSE), missions.changes)
    }
}
