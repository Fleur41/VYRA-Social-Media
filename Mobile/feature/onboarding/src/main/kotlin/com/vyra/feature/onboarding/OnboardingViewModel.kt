package com.vyra.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.FollowStatus
import com.vyra.core.data.OnboardingRepository
import com.vyra.core.data.PeopleRepository
import com.vyra.core.data.User
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OnboardingPhase { CHECKING, INTERESTS, PEOPLE, DONE }

data class OnboardingState(
    val phase: OnboardingPhase = OnboardingPhase.CHECKING,
    /** Hashtags in use now, shown before the built-in ones. */
    val trending: List<String> = emptyList(),
    /** In the order they were picked. */
    val chosen: List<String> = emptyList(),
    val personalization: Boolean = false,
    /** Null while loading. */
    val people: List<User>? = null,
    val follows: Map<String, FollowStatus> = emptyMap(),
    val busy: Set<String> = emptySet(),
    val saving: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val onboarding: OnboardingRepository,
    private val people: PeopleRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    init {
        // Checked again for each account that signs in on this phone.
        viewModelScope.launch {
            onboarding.account.collectLatest { id ->
                _state.value = OnboardingState()
                if (id == null) {
                    // Just signed in, the account is on its way. If it never comes, don't keep the person waiting.
                    delay(NO_ACCOUNT_WAIT)
                    _state.update { it.copy(phase = OnboardingPhase.DONE) }
                    return@collectLatest
                }
                if (!onboarding.isNeeded()) {
                    _state.update { it.copy(phase = OnboardingPhase.DONE) }
                    return@collectLatest
                }
                _state.update { it.copy(phase = OnboardingPhase.INTERESTS) }
                coroutineScope {
                    launch { onboarding.trendingInterests().let { tags -> _state.update { it.copy(trending = tags) } } }
                    launch { onboarding.suggestedPeople().let { users -> _state.update { it.copy(people = users) } } }
                }
            }
        }
    }

    fun toggle(interest: String) = _state.update {
        when {
            interest in it.chosen -> it.copy(chosen = it.chosen - interest)
            it.chosen.size >= OnboardingRepository.MAX_INTERESTS -> it
            else -> it.copy(chosen = it.chosen + interest)
        }
    }

    fun setPersonalization(on: Boolean) = _state.update { it.copy(personalization = on) }

    fun next() = _state.update { it.copy(phase = OnboardingPhase.PEOPLE, error = null) }

    fun back() = _state.update { it.copy(phase = OnboardingPhase.INTERESTS, error = null) }

    /** Follows, or takes back a follow or a request. */
    fun toggleFollow(user: User) {
        val name = user.username
        if (name in _state.value.busy) return
        val follow = (_state.value.follows[name] ?: FollowStatus.NONE) == FollowStatus.NONE
        _state.update { it.copy(busy = it.busy + name, error = null) }
        viewModelScope.launch {
            val result = people.setFollowing(name, follow)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(busy = it.busy - name, follows = it.follows + (name to result.data))
                    is Outcome.Failure -> it.copy(busy = it.busy - name, error = result.error)
                }
            }
        }
    }

    fun finish() {
        val now = _state.value
        if (now.saving) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = onboarding.finish(now.chosen, now.personalization)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(saving = false, phase = OnboardingPhase.DONE)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }

    /** Closes without saving, so it shows again next time. For when saving keeps failing. */
    fun later() = _state.update { it.copy(phase = OnboardingPhase.DONE) }

    internal companion object {
        const val NO_ACCOUNT_WAIT = 3_000L
    }
}
