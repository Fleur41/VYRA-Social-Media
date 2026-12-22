package com.vyra.feature.onboarding

import androidx.paging.PagingData
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.OnboardingRepository
import com.vyra.core.data.Connection
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Profile
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun user(name: String) = User("id-$name", name, name.replaceFirstChar(Char::uppercase), null, false)

private class FakeOnboarding : OnboardingRepository {
    override val account = MutableStateFlow<String?>("me")
    var needed = true
    var result: Outcome<Unit> = Outcome.Success(Unit)
    val finished = mutableListOf<Pair<List<String>, Boolean>>()

    override suspend fun isNeeded() = needed
    override suspend fun trendingInterests() = listOf("afrobeats", "music")
    override suspend fun suggestedPeople() = listOf(user("amina"), user("ben"))
    override suspend fun finish(interests: List<String>, personalization: Boolean) =
        result.also { finished += interests to personalization }
}

private class FakePeople : PeopleRepository {
    override suspend fun setMuted(username: String, mute: Boolean) = Outcome.Success(Unit)
    override suspend fun setRestricted(username: String, restrict: Boolean) = Outcome.Success(Unit)
    override suspend fun setCloseFriend(username: String, add: Boolean) = Outcome.Success(Unit)
    override suspend fun setStoryHidden(username: String, hide: Boolean) = Outcome.Success(Unit)
    override suspend fun everyone(list: PeopleList) = Outcome.Success(emptyList<User>())
    override val followChanges = MutableStateFlow(0)
    val follows = mutableListOf<Pair<String, Boolean>>()

    override suspend fun profile(username: String): Outcome<Profile> = Outcome.Failure(AppError.Unexpected)
    override fun search(query: String): Flow<PagingData<User>> = flowOf(PagingData.empty())
    override fun people(list: PeopleList, username: String): Flow<PagingData<User>> = flowOf(PagingData.empty())
    override suspend fun setFollowing(username: String, follow: Boolean): Outcome<FollowStatus> {
        follows += username to follow
        return Outcome.Success(if (follow) FollowStatus.FOLLOWING else FollowStatus.NONE)
    }
    override suspend fun answerRequest(username: String, accept: Boolean) = Outcome.Success(Unit)
    override suspend fun block(username: String) = Outcome.Success(Unit)
    override suspend fun unblock(username: String) = Outcome.Success(Unit)
    override fun connections(list: PeopleList, username: String): Flow<PagingData<Connection>> = flowOf(PagingData.empty())
    override suspend fun removeFollower(username: String) = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val onboarding = FakeOnboarding()
    private val people = FakePeople()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `an account that has done it goes straight in`() = runTest(dispatcher) {
        onboarding.needed = false
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        assertEquals(OnboardingPhase.DONE, model.state.value.phase)
    }

    @Test fun `a new account sees interests with trending tags and people`() = runTest(dispatcher) {
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        val state = model.state.value
        assertEquals(OnboardingPhase.INTERESTS, state.phase)
        assertEquals(listOf("afrobeats", "music"), state.trending)
        assertEquals(listOf("amina", "ben"), state.people?.map { it.username })
        assertEquals(false, state.personalization)
    }

    @Test fun `what was picked and the opt-in are saved together at the end`() = runTest(dispatcher) {
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        model.toggle("music")
        model.toggle("art")
        model.toggle("music")
        model.setPersonalization(true)
        model.next()
        model.finish()
        runCurrent()
        assertEquals(listOf(listOf("art") to true), onboarding.finished)
        assertEquals(OnboardingPhase.DONE, model.state.value.phase)
    }

    @Test fun `following twice takes it back`() = runTest(dispatcher) {
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        model.toggleFollow(user("amina"))
        runCurrent()
        assertEquals(FollowStatus.FOLLOWING, model.state.value.follows["amina"])
        model.toggleFollow(user("amina"))
        runCurrent()
        assertEquals(listOf("amina" to true, "amina" to false), people.follows)
        assertEquals(FollowStatus.NONE, model.state.value.follows["amina"])
    }

    @Test fun `a failed save stays, and can be left for later`() = runTest(dispatcher) {
        onboarding.result = Outcome.Failure(AppError.Offline)
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        model.next()
        model.finish()
        runCurrent()
        assertEquals(OnboardingPhase.PEOPLE, model.state.value.phase)
        assertEquals(AppError.Offline, model.state.value.error)
        model.later()
        assertEquals(OnboardingPhase.DONE, model.state.value.phase)
    }

    @Test fun `no more interests than the server keeps`() = runTest(dispatcher) {
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        repeat(OnboardingRepository.MAX_INTERESTS + 5) { model.toggle("tag$it") }
        assertEquals(OnboardingRepository.MAX_INTERESTS, model.state.value.chosen.size)
    }

    @Test fun `without an account it doesn't wait forever`() = runTest(dispatcher) {
        onboarding.account.value = null
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        assertEquals(OnboardingPhase.CHECKING, model.state.value.phase)
        advanceTimeBy(OnboardingViewModel.NO_ACCOUNT_WAIT + 1)
        assertEquals(OnboardingPhase.DONE, model.state.value.phase)
    }

    @Test fun `another account is checked again`() = runTest(dispatcher) {
        onboarding.needed = false
        val model = OnboardingViewModel(onboarding, people)
        runCurrent()
        onboarding.needed = true
        onboarding.account.value = "someone-else"
        runCurrent()
        assertTrue(model.state.value.phase == OnboardingPhase.INTERESTS)
    }
}
