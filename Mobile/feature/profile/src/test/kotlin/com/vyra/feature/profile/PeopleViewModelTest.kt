package com.vyra.feature.profile

import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.PeopleList
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.Profile
import com.vyra.core.data.ProfileChanges
import com.vyra.core.data.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

internal object Me : AccountRepository {
    override val account = MutableStateFlow<Account?>(
        Account("1", "amina", "a@example.com", true, "Amina", null, false, "", "", "", false, 0, 0, 0),
    )
    override suspend fun refresh() = Outcome.Success(Unit)
    override suspend fun update(changes: ProfileChanges) = Outcome.Success(Unit)
    override suspend fun setPhoto(jpeg: ByteArray) = Outcome.Success(Unit)
    override suspend fun removePhoto() = Outcome.Success(Unit)
}

@OptIn(ExperimentalCoroutinesApi::class)
class PeopleViewModelTest {
    private val calls = mutableListOf<String>()
    private var answer: Outcome<*> = Outcome.Success(Unit)
    private val profile = Profile(
        User("1", "amina", "Amina", null, false), "", "", "", false, 3, 12, 7, null, false, false, canViewContent = true,
    )

    /** Only answers what the view model asks. */
    private val people = Proxy.newProxyInstance(PeopleRepository::class.java.classLoader, arrayOf(PeopleRepository::class.java)) { _, method, args ->
        when (method.name) {
            "profile" -> Outcome.Success(profile)
            "setFollowing" -> answer.also { calls += "follow ${args[0]} ${args[1]}" }.let {
                if (it is Outcome.Success) Outcome.Success(if (args[1] == true) FollowStatus.FOLLOWING else FollowStatus.NONE) else it
            }
            "setMuted" -> answer.also { calls += "mute ${args[0]} ${args[1]}" }
            "setRestricted" -> answer.also { calls += "restrict ${args[0]} ${args[1]}" }
            "removeFollower" -> answer.also { calls += "remove ${args[0]}" }
            else -> error(method.name)
        }
    } as PeopleRepository

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `followers and following show their counts in the tabs`() {
        val model = PeopleViewModel(PeopleList.FOLLOWING, "amina", people, Me)
        assertTrue(model.tabbed)
        assertEquals(12, model.state.value.followersCount)
        assertEquals(7, model.state.value.followingCount)
        assertEquals(false, PeopleViewModel(PeopleList.BLOCKED, "amina", people, Me).tabbed)
    }

    @Test fun `following from the list changes only that row`() {
        val model = PeopleViewModel(PeopleList.FOLLOWERS, "ben", people, Me)
        model.setFollowing("cleo", true)
        assertEquals(mapOf("cleo" to FollowStatus.FOLLOWING), model.state.value.following)
        model.setFollowing("cleo", false)
        assertEquals(FollowStatus.NONE, model.state.value.following["cleo"])
        assertEquals(listOf("follow cleo true", "follow cleo false"), calls)
    }

    @Test fun `a removed follower leaves the list and the count, and a failure says why`() {
        val model = PeopleViewModel(PeopleList.FOLLOWERS, "amina", people, Me)
        model.removeFollower("ben")
        assertEquals(setOf("ben"), model.state.value.gone)
        assertEquals(11, model.state.value.followersCount)
        answer = Outcome.Failure(AppError.Offline)
        model.removeFollower("cleo")
        assertEquals(AppError.Offline, model.state.value.error)
        assertEquals(setOf("ben"), model.state.value.gone)
        assertEquals(emptySet<String>(), model.state.value.busy)
    }

    @Test fun `someone unmuted leaves the muted accounts`() {
        val model = PeopleViewModel(PeopleList.MUTED, "amina", people, Me)
        model.unmute("ben")
        assertEquals(listOf("mute ben false"), calls)
        assertEquals(setOf("ben"), model.state.value.gone)
    }

    @Test fun `someone unrestricted leaves the restricted accounts`() {
        val model = PeopleViewModel(PeopleList.RESTRICTED, "amina", people, Me)
        model.unrestrict("ben")
        assertEquals(listOf("restrict ben false"), calls)
        assertEquals(setOf("ben"), model.state.value.gone)
    }
}
