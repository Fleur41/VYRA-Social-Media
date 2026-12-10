package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.EnrollmentDto
import com.vyra.core.network.MissionApi
import com.vyra.core.network.MissionDto
import com.vyra.core.network.MissionStepDto
import com.vyra.core.network.MissionSummaryDto
import com.vyra.core.network.Paths
import com.vyra.core.network.RemindersDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

enum class MissionCategory(val api: String) {
    CREATE("create"),
    LEARN("learn"),
    LANGUAGE("language"),
    COMMUNITY("community"),
    CAREER("career"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api }
    }
}

/** A mission anyone can start. Titles and texts are written by VYRA's staff, in English for now. */
data class MissionSummary(
    val slug: String,
    val title: String,
    val summary: String,
    val category: MissionCategory?,
    val durationDays: Int,
    val rewardBadge: String,
    val rewardPoints: Int,
    val stepCount: Int,
    /** Why it was suggested: interests this person chose. */
    val matchedInterests: List<String> = emptyList(),
)

data class MissionResource(val title: String, val url: String)

data class MissionStep(
    val id: Int,
    val title: String,
    val description: String,
    /** How many times, for steps such as "Publish two posts". */
    val target: Int,
    val resources: List<MissionResource>,
    /** Done by doing it in VYRA, instead of being marked done. */
    val isAutomatic: Boolean,
)

data class Mission(val summary: MissionSummary, val goal: String, val steps: List<MissionStep>)

data class MissionSuggestions(val isPersonal: Boolean, val explanation: String, val missions: List<MissionSummary>)

enum class EnrollmentStatus(val api: String) {
    ACTIVE("active"),
    PAUSED("paused"),
    COMPLETED("completed"),
    CANCELLED("cancelled"),
    ;

    companion object {
        fun of(api: String) = entries.find { it.api == api } ?: CANCELLED
    }
}

data class StepProgress(val step: MissionStep, val count: Int, val isDone: Boolean)

/** Someone's own mission: one they started. */
data class Enrollment(
    val id: String,
    val mission: MissionSummary,
    val status: EnrollmentStatus,
    val percent: Int,
    val steps: List<StepProgress>,
    val dueAt: Instant,
    val isOverdue: Boolean,
    val remindersEnabled: Boolean,
) {
    val doneSteps get() = steps.count { it.isDone }
    val isOngoing get() = status == EnrollmentStatus.ACTIVE || status == EnrollmentStatus.PAUSED
}

enum class EnrollmentChange(val api: String) { PAUSE("pause"), RESUME("resume"), CANCEL("cancel") }

internal fun MissionSummaryDto.toSummary() = MissionSummary(
    slug = slug,
    title = title,
    summary = summary,
    category = MissionCategory.of(category),
    durationDays = durationDays,
    rewardBadge = rewardBadge,
    rewardPoints = rewardPoints,
    stepCount = stepCount,
    matchedInterests = matchedInterests.orEmpty(),
)

internal fun MissionStepDto.toStep() = MissionStep(
    id = id,
    title = title,
    description = description,
    target = targetCount,
    resources = resources.map { MissionResource(it.title, it.url) },
    isAutomatic = completesAutomatically,
)

internal fun MissionDto.toMission() = Mission(
    summary = MissionSummary(slug, title, summary, MissionCategory.of(category), durationDays, rewardBadge, rewardPoints, steps.size),
    goal = goal,
    steps = steps.sortedBy { it.position }.map { it.toStep() },
)

internal fun EnrollmentDto.toEnrollment() = Enrollment(
    id = id,
    mission = mission.toSummary(),
    status = EnrollmentStatus.of(status),
    percent = percentComplete,
    steps = progress.sortedBy { it.step.position }.map { StepProgress(it.step.toStep(), it.count, it.completedAt != null) },
    dueAt = instant(dueAt),
    isOverdue = isOverdue,
    remindersEnabled = remindersEnabled,
)

/** AURI Missions: opt-in challenges with steps, progress and a reward. Never saved on the phone. */
interface MissionRepository {
    /** This person's missions, newest first, as last loaded or changed. */
    val mine: StateFlow<List<Enrollment>>

    suspend fun refreshMine(): Outcome<Unit>
    suspend fun catalog(): Outcome<List<MissionSummary>>
    suspend fun suggested(): Outcome<MissionSuggestions>
    suspend fun mission(slug: String): Outcome<Mission>
    suspend fun join(slug: String): Outcome<Enrollment>
    suspend fun enrollment(id: String): Outcome<Enrollment>
    suspend fun completeStep(enrollmentId: String, stepId: Int): Outcome<Enrollment>
    suspend fun change(enrollmentId: String, change: EnrollmentChange): Outcome<Enrollment>
    suspend fun setReminders(enrollmentId: String, enabled: Boolean): Outcome<Enrollment>

    /** All points earned. They have no cash value and can't be spent yet. */
    suspend fun points(): Outcome<Int>

    /** Forgets everything when someone signs out. */
    fun clear()
}

@Singleton
internal class DefaultMissionRepository @Inject constructor(
    private val api: MissionApi,
    private val caller: ApiCaller,
) : MissionRepository {
    private val _mine = MutableStateFlow<List<Enrollment>>(emptyList())
    override val mine: StateFlow<List<Enrollment>> = _mine.asStateFlow()

    override suspend fun refreshMine(): Outcome<Unit> = caller.call {
        val all = mutableListOf<Enrollment>()
        var path: String? = Paths.MY_MISSIONS
        var pages = 0
        // Only a handful in practice, but never more than a few pages.
        while (path != null && pages++ < MAX_PAGES) {
            val page = api.enrollments(path)
            all += page.results.map { it.toEnrollment() }
            path = page.nextPath
        }
        _mine.value = all
    }

    override suspend fun catalog() = caller.call { api.missions() }.map { list -> list.map { it.toSummary() } }

    override suspend fun suggested() = caller.call { api.suggested() }
        .map { MissionSuggestions(it.personalized, it.explanation, it.results.map { m -> m.toSummary() }) }

    override suspend fun mission(slug: String) = caller.call { api.mission(slug) }.map { it.toMission() }

    override suspend fun join(slug: String) = keep { api.join(slug) }

    override suspend fun enrollment(id: String) = keep { api.enrollment(id) }

    override suspend fun completeStep(enrollmentId: String, stepId: Int) = keep { api.completeStep(enrollmentId, stepId) }

    override suspend fun change(enrollmentId: String, change: EnrollmentChange) =
        keep { api.change(enrollmentId, change.api) }

    override suspend fun setReminders(enrollmentId: String, enabled: Boolean) =
        keep { api.setReminders(enrollmentId, RemindersDto(enabled)) }

    override suspend fun points() = caller.call { api.points() }.map { it.total }

    override fun clear() {
        _mine.value = emptyList()
    }

    /** Every list showing the mission shows the change at once. */
    private suspend fun keep(block: suspend () -> EnrollmentDto) = caller.call(block).map { dto ->
        dto.toEnrollment().also { changed ->
            _mine.update { list ->
                if (list.any { it.id == changed.id }) list.map { if (it.id == changed.id) changed else it } else listOf(changed) + list
            }
        }
    }

    private companion object {
        const val MAX_PAGES = 5
    }
}
