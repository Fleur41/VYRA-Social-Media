package com.vyra.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AccountPreferences
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.AllowedPeople
import com.vyra.core.data.Language
import com.vyra.core.data.OnboardingRepository
import com.vyra.core.data.PreferenceChanges
import com.vyra.core.data.PreferencesRepository
import com.vyra.core.data.ProfileChanges
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object PrivacyRoute

@Serializable
data object InterestsRoute

@Serializable
data object LanguageRoute

data class PrivacyState(
    val preferences: AccountPreferences? = null,
    val isPrivate: Boolean? = null,
    val saving: Boolean = false,
    val error: AppError? = null,
) {
    val loaded get() = preferences != null && isPrivate != null
}

/** Each switch is saved as it's changed, and goes back if the server doesn't take it. */
@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val preferences: PreferencesRepository,
    private val accounts: AccountRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(PrivacyState())
    val state: StateFlow<PrivacyState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            accounts.account.collect { account ->
                // While a change is on its way, the stored one is still the old one.
                _state.update { if (it.saving || account == null) it else it.copy(isPrivate = account.isPrivate) }
            }
        }
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            // It may have been changed on another device. Without an answer, the stored one is shown.
            val account = async { accounts.refresh() }
            val result = preferences.load()
            val refreshed = account.await()
            _state.update {
                when {
                    result is Outcome.Failure -> it.copy(error = result.error)
                    refreshed is Outcome.Failure && it.isPrivate == null -> it.copy(error = refreshed.error)
                    else -> it.copy(preferences = (result as Outcome.Success).data)
                }
            }
        }
    }

    fun setPrivate(on: Boolean) = save({ it.copy(isPrivate = on) }) { accounts.update(ProfileChanges(isPrivate = on)) }

    fun setMentions(from: AllowedPeople) = change(PreferenceChanges(mentions = from)) { it.copy(mentions = from) }

    fun setTags(from: AllowedPeople) = change(PreferenceChanges(tags = from)) { it.copy(tags = from) }

    fun setReviewTags(on: Boolean) = change(PreferenceChanges(reviewTags = on)) { it.copy(reviewTags = on) }

    fun setMessageRequests(on: Boolean) = change(PreferenceChanges(messageRequests = on)) { it.copy(messageRequests = on) }

    fun setReadReceipts(on: Boolean) = change(PreferenceChanges(readReceipts = on)) { it.copy(readReceipts = on) }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun change(changes: PreferenceChanges, apply: (AccountPreferences) -> AccountPreferences) =
        save({ it.copy(preferences = it.preferences?.let(apply)) }) { preferences.update(changes) }

    /** One change at a time, so the last one sent is the one that stays. */
    private fun save(apply: (PrivacyState) -> PrivacyState, request: suspend () -> Outcome<*>) {
        val before = _state.value
        if (before.saving || !before.loaded) return
        _state.value = apply(before).copy(saving = true, error = null)
        viewModelScope.launch {
            val failure = request() as? Outcome.Failure
            _state.update { if (failure == null) it.copy(saving = false) else before.copy(error = failure.error) }
        }
    }
}

data class InterestsState(
    val saved: AccountPreferences? = null,
    val chosen: List<String> = emptyList(),
    val personalization: Boolean = false,
    /** Hashtags to offer before the built-in ones: their own, so they can be taken off, and what's in use now. */
    val extra: List<String> = emptyList(),
    val saving: Boolean = false,
    val done: Boolean = false,
    val error: AppError? = null,
) {
    val canSave: Boolean
        get() = saved != null && !saving && (chosen.toSet() != saved.interests.toSet() || personalization != saved.personalization)
}

@HiltViewModel
class InterestsViewModel @Inject constructor(
    private val preferences: PreferencesRepository,
    private val onboarding: OnboardingRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(InterestsState())
    val state: StateFlow<InterestsState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            when (val result = preferences.load()) {
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
                is Outcome.Success -> {
                    val saved = result.data
                    _state.update {
                        it.copy(saved = saved, chosen = saved.interests, personalization = saved.personalization, extra = saved.interests)
                    }
                    val trending = onboarding.trendingInterests()
                    _state.update { it.copy(extra = (it.extra + trending).distinct()) }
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

    fun save() {
        val form = _state.value
        if (!form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = preferences.update(PreferenceChanges(interests = form.chosen, personalization = form.personalization))
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(saving = false, saved = result.data, done = true)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

data class LanguageState(
    val languages: List<Language>? = null,
    val translateTo: String? = null,
    val saving: Boolean = false,
    val error: AppError? = null,
) {
    val loaded get() = languages != null && translateTo != null
}

@HiltViewModel
class LanguageViewModel @Inject constructor(private val preferences: PreferencesRepository) : ViewModel() {
    private val _state = MutableStateFlow(LanguageState())
    val state: StateFlow<LanguageState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val languages = async { preferences.languages() }
            val saved = preferences.load()
            val all = languages.await()
            _state.update {
                when {
                    saved is Outcome.Failure -> it.copy(error = saved.error)
                    all is Outcome.Failure -> it.copy(error = all.error)
                    else -> it.copy(
                        languages = (all as Outcome.Success).data,
                        translateTo = (saved as Outcome.Success).data.translateTo,
                    )
                }
            }
        }
    }

    /** The app has already changed. The server only tells AURI, so a failure isn't worth a message. */
    fun onAppLanguage(shown: String) {
        viewModelScope.launch { preferences.update(PreferenceChanges(appLanguage = shown)) }
    }

    fun setTranslateTo(code: String) {
        val before = _state.value
        if (before.saving || before.translateTo == code) return
        _state.update { it.copy(translateTo = code, saving = true, error = null) }
        viewModelScope.launch {
            val failure = preferences.update(PreferenceChanges(translateTo = code)) as? Outcome.Failure
            _state.update {
                if (failure == null) it.copy(saving = false) else it.copy(translateTo = before.translateTo, saving = false, error = failure.error)
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}
