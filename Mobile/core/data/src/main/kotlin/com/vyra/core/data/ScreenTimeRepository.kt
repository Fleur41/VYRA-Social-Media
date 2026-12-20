package com.vyra.core.data

import android.os.SystemClock
import com.vyra.core.common.AppScope
import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.database.AccountDao
import com.vyra.core.datastore.AppPreferences
import com.vyra.core.datastore.StoredScreenTime
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.ScreenTimeApi
import com.vyra.core.network.TimeLimitsDto
import com.vyra.core.network.UsageReportDto
import com.vyra.core.network.UsageSummaryDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** In minutes; `null` is off. The account's, so they're the same on every device. */
data class TimeLimits(val daily: Int? = null, val breaks: Int? = null)

data class DayTime(val date: LocalDate, val seconds: Int)

/** The last seven [days], today last. */
data class ScreenTime(val days: List<DayTime>, val averageSeconds: Int, val limits: TimeLimits)

/** Something to tell the person now, with the minutes they chose. */
sealed interface TimeReminder {
    val minutes: Int

    data class DailyLimit(override val minutes: Int) : TimeReminder
    data class Break(override val minutes: Int) : TimeReminder
}

/** Time in the app. This phone counts it and keeps to the limits, also offline; the server adds up the days. */
interface ScreenTimeRepository {
    /** Until [dismiss]. */
    val reminder: StateFlow<TimeReminder?>

    /** Counts until it's cancelled: to run while the app is on screen. */
    suspend fun count()

    /** A reached daily limit isn't mentioned again that day; the time until the next break starts over. */
    suspend fun dismiss()

    suspend fun load(): Outcome<ScreenTime>
    suspend fun setLimits(limits: TimeLimits): Outcome<TimeLimits>
    suspend fun clear()
}

@Singleton
internal class DefaultScreenTimeRepository(
    private val api: ScreenTimeApi,
    private val caller: ApiCaller,
    private val preferences: AppPreferences,
    private val accounts: AccountDao,
    private val scope: CoroutineScope,
    /** Milliseconds that only ever go up, whatever is done to the phone's clock. */
    private val elapsed: () -> Long,
    private val today: () -> LocalDate,
) : ScreenTimeRepository {

    @Inject constructor(
        api: ScreenTimeApi,
        caller: ApiCaller,
        preferences: AppPreferences,
        accounts: AccountDao,
        @AppScope scope: CoroutineScope,
    ) : this(api, caller, preferences, accounts, scope, SystemClock::elapsedRealtime, LocalDate::now)

    private val _reminder = MutableStateFlow<TimeReminder?>(null)
    override val reminder = _reminder.asStateFlow()

    /** Time in the app since the last break. */
    private var sittingMs = 0L
    private var leftAt: Long? = null

    /** One request at a time: the answer to an earlier report would bring back limits that were just changed. */
    private val requests = Mutex()

    override suspend fun count() {
        val account = accounts.observe().filterNotNull().first().id
        // What's left of an earlier day is sent before today's count takes its place.
        preferences.screenTime.first()?.takeIf { it.accountId == account && it.date != today().toString() }?.let(::send)
        preferences.updateScreenTime { it.on(account, today().toString()) }
        var last = elapsed()
        if (last - (leftAt ?: last) >= BREAK_MS) sittingMs = 0
        scope.launch { report() }
        var reportedAt = last
        // Less than a second is carried over to the next count.
        suspend fun add() {
            val seconds = ((elapsed() - last) / 1000).toInt()
            last += seconds * 1000L
            sittingMs += seconds * 1000L
            add(account, seconds)
        }
        try {
            while (true) {
                delay(TICK_MS)
                add()
                if (last - reportedAt >= REPORT_MS) {
                    reportedAt = last
                    scope.launch { report() }
                }
            }
        } finally {
            withContext(NonCancellable) {
                add()
                leftAt = elapsed()
                scope.launch { report() }
            }
        }
    }

    override suspend fun dismiss() {
        val shown = _reminder.value ?: return
        sittingMs = 0
        _reminder.value = null
        if (shown is TimeReminder.DailyLimit) preferences.updateScreenTime { it?.copy(limitShownOn = it.date) }
    }

    override suspend fun load() = report().map { summary ->
        ScreenTime(
            days = summary.days.map { DayTime(LocalDate.parse(it.date), it.seconds) },
            averageSeconds = summary.averageSeconds,
            limits = TimeLimits(summary.dailyLimit, summary.breakReminder),
        )
    }

    override suspend fun setLimits(limits: TimeLimits): Outcome<TimeLimits> = requests.withLock {
        val account = preferences.screenTime.first()?.accountId
        caller.call { api.setLimits(TimeLimitsDto(limits.daily, limits.breaks)) }.map { saved ->
            val stored = preferences.updateScreenTime {
                when {
                    it == null || it.accountId != account -> it
                    // A new limit can be reached again today.
                    it.dailyLimit != saved.dailyLimit ->
                        it.copy(dailyLimit = saved.dailyLimit, breakReminder = saved.breakReminder, limitShownOn = null)
                    else -> it.copy(breakReminder = saved.breakReminder)
                }
            }
            _reminder.value = null
            remind(stored)
            TimeLimits(saved.dailyLimit, saved.breakReminder)
        }
    }

    override suspend fun clear() {
        preferences.updateScreenTime { null }
        _reminder.value = null
        sittingMs = 0
        leftAt = null
    }

    private suspend fun add(account: String, seconds: Int) {
        val date = today().toString()
        var finished: StoredScreenTime? = null
        val stored = preferences.updateScreenTime {
            finished = null
            when {
                // Signed out meanwhile, or someone else signed in.
                it == null || it.accountId != account -> it
                it.date == date -> it.copy(seconds = minOf(it.seconds + seconds, DAY_SECONDS))
                else -> {
                    finished = it
                    it.on(account, date).copy(seconds = seconds)
                }
            }
        }
        finished?.let(::send)
        if (stored?.accountId == account) remind(stored)
    }

    private fun remind(time: StoredScreenTime?) {
        if (_reminder.value != null || time == null) return
        val limit = time.dailyLimit
        val breaks = time.breakReminder
        _reminder.value = when {
            limit != null && time.seconds >= limit * 60 && time.limitShownOn != time.date -> TimeReminder.DailyLimit(limit)
            breaks != null && sittingMs >= breaks * 60_000L -> TimeReminder.Break(breaks)
            else -> null
        }
    }

    /** A day that's over: the answer doesn't matter. */
    private fun send(time: StoredScreenTime) {
        scope.launch { caller.call { api.report(UsageReportDto(time.date, time.seconds)) } }
    }

    /** The server's total is higher when another device counted more; this one goes on from there. */
    private suspend fun report(): Outcome<UsageSummaryDto> = requests.withLock {
        val time = preferences.screenTime.first()
        val date = time?.date ?: today().toString()
        val result = caller.call { api.report(UsageReportDto(date, time?.seconds ?: 0)) }
        if (result is Outcome.Success && time != null) {
            val answer = result.data
            preferences.updateScreenTime {
                if (it?.accountId != time.accountId) return@updateScreenTime it
                it.copy(
                    seconds = if (it.date == date) maxOf(it.seconds, answer.todaySeconds) else it.seconds,
                    dailyLimit = answer.dailyLimit,
                    breakReminder = answer.breakReminder,
                )
            }
        }
        result
    }

    internal companion object {
        const val TICK_MS = 15_000L
        const val REPORT_MS = 5 * 60_000L

        /** Away this long counts as a break. */
        const val BREAK_MS = 5 * 60_000L
        const val DAY_SECONDS = 86_400
    }
}

/** The same account's limits on another [date], or nothing yet for another account. */
private fun StoredScreenTime?.on(account: String, date: String) = when {
    this == null || accountId != account -> StoredScreenTime(account, date)
    this.date == date -> this
    else -> copy(date = date, seconds = 0)
}
