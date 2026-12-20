package com.vyra.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.squareup.moshi.Moshi
import com.vyra.core.database.AccountDao
import com.vyra.core.database.AccountEntity
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.ScreenTimeApi
import com.vyra.core.network.TimeLimitsDto
import com.vyra.core.network.UsageReportDto
import com.vyra.core.network.UsageSummaryDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.LocalDate

private class FakeScreenTimeApi : ScreenTimeApi {
    val reports = mutableListOf<UsageReportDto>()
    var limits = TimeLimitsDto(null, null)
    var elsewhere = 0
    var offline = false
    override suspend fun report(body: UsageReportDto): UsageSummaryDto {
        if (offline) throw IOException()
        reports += body
        return UsageSummaryDto(maxOf(body.seconds, elsewhere), 0, emptyList(), limits.dailyLimit, limits.breakReminder)
    }
    override suspend fun setLimits(body: TimeLimitsDto) = body.also { limits = it }
}

private object MyAccount : AccountDao {
    private val account = AccountEntity("id-me", "me", "", true, "Me", null, false, "", "", "", false, 0, 0, 0)
    override fun observe() = flowOf(account)
    override suspend fun insert(account: AccountEntity) = Unit
    override suspend fun clear() = Unit
}

private const val MINUTE = 60_000L

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenTimeRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val api = FakeScreenTimeApi()
    private var today = LocalDate.parse("2026-12-20")
    private lateinit var preferences: AppPreferences

    private fun test(body: suspend TestScope.(ScreenTimeRepository) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("p.preferences_pb") }
        preferences = AppPreferences(store)
        body(
            DefaultScreenTimeRepository(
                api, ApiCaller(Moshi.Builder().build()), preferences, MyAccount, backgroundScope, { currentTime }, { today },
            ),
        )
    }

    private suspend fun TestScope.use(repository: ScreenTimeRepository, ms: Long) {
        val job = launch { repository.count() }
        advanceTimeBy(ms)
        runCurrent()
        job.cancelAndJoin()
        runCurrent()
    }

    private suspend fun seconds() = preferences.screenTime.first()?.seconds

    @Test fun `only time on screen counts, and the total is sent on leaving`() = test { repository ->
        use(repository, 100_000)
        advanceTimeBy(60 * MINUTE)
        use(repository, 20_000)
        assertEquals(120, seconds())
        assertEquals(UsageReportDto("2026-12-20", 120), api.reports.last())
    }

    @Test fun `it goes on from what another device counted`() = test { repository ->
        api.elsewhere = 600
        use(repository, 30_000)
        assertEquals(630, seconds())
    }

    @Test fun `midnight starts a new day after sending the old one`() = test { repository ->
        val job = launch { repository.count() }
        advanceTimeBy(60_000)
        runCurrent()
        today = today.plusDays(1)
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(15, seconds())
        assertEquals(UsageReportDto("2026-12-20", 60), api.reports.last())
        job.cancelAndJoin()
    }

    @Test fun `the daily limit is told once a day, also offline`() = test { repository ->
        api.limits = TimeLimitsDto(5, null)
        use(repository, MINUTE)
        api.offline = true
        use(repository, 4 * MINUTE)
        assertEquals(TimeReminder.DailyLimit(5), repository.reminder.value)
        repository.dismiss()
        use(repository, 10 * MINUTE)
        assertNull(repository.reminder.value)
        today = today.plusDays(1)
        use(repository, 5 * MINUTE)
        assertEquals(TimeReminder.DailyLimit(5), repository.reminder.value)
    }

    @Test fun `a break is suggested after using it without one`() = test { repository ->
        api.limits = TimeLimitsDto(null, 10)
        use(repository, 6 * MINUTE)
        advanceTimeBy(5 * MINUTE)
        use(repository, 6 * MINUTE)
        assertNull(repository.reminder.value)
        advanceTimeBy(MINUTE)
        use(repository, 4 * MINUTE)
        assertEquals(TimeReminder.Break(10), repository.reminder.value)
        repository.dismiss()
        use(repository, 9 * MINUTE)
        assertNull(repository.reminder.value)
    }

    @Test fun `turning a limit off takes its reminder away`() = test { repository ->
        api.limits = TimeLimitsDto(5, null)
        use(repository, 5 * MINUTE)
        repository.setLimits(TimeLimits())
        assertNull(repository.reminder.value)
        use(repository, MINUTE)
        assertNull(repository.reminder.value)
    }

    @Test fun `signing out while it counts leaves nothing behind`() = test { repository ->
        val job = launch { repository.count() }
        advanceTimeBy(20_000)
        repository.clear()
        job.cancelAndJoin()
        runCurrent()
        assertNull(preferences.screenTime.first())
    }
}
