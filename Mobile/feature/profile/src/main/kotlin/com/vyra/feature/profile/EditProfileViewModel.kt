package com.vyra.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.Account
import com.vyra.core.data.AccountRepository
import com.vyra.core.data.PhotoEncoder
import com.vyra.core.data.ProfileChanges
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileForm(
    val displayName: String = "",
    val username: String = "",
    val bio: String = "",
    val website: String = "",
    val location: String = "",
    val isPrivate: Boolean = false,
)

data class EditProfileState(
    /** `null` until the saved profile is read. Its photo changes as soon as a new one is chosen. */
    val saved: Account? = null,
    val form: ProfileForm = ProfileForm(),
    val saving: Boolean = false,
    val changingPhoto: Boolean = false,
    val unreadablePhoto: Boolean = false,
    val error: AppError? = null,
    val done: Boolean = false,
) {
    val changes: ProfileChanges? = saved?.let { form.changesFrom(it) }
    val canSave get() = changes != null && form.username.isNotBlank() && !saving && !changingPhoto
    fun fieldError(name: String) = (error as? AppError.Api)?.fields?.get(name)
}

@HiltViewModel
class EditProfileViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val encoder: PhotoEncoder,
) : ViewModel() {
    private val _state = MutableStateFlow(EditProfileState())
    val state: StateFlow<EditProfileState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            accounts.account.filterNotNull().collect { account ->
                // Later updates, such as a new photo, must not undo what's being typed.
                _state.update { it.copy(saved = account, form = if (it.saved == null) account.toForm() else it.form) }
            }
        }
    }

    fun edit(change: (ProfileForm) -> ProfileForm) = _state.update {
        if (it.saving) it else it.copy(form = change(it.form).limited(), error = null)
    }

    fun save() {
        val state = _state.value
        val changes = state.changes
        if (changes == null || !state.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = accounts.update(changes)
            _state.update {
                if (result is Outcome.Failure) it.copy(saving = false, error = result.error) else it.copy(done = true)
            }
        }
    }

    fun setPhoto(uri: String) = changePhoto {
        val jpeg = encoder.encode(uri, AVATAR_SIDE)
        if (jpeg == null) {
            _state.update { it.copy(unreadablePhoto = true) }
            null
        } else {
            accounts.setPhoto(jpeg)
        }
    }

    fun removePhoto() = changePhoto { accounts.removePhoto() }

    private fun changePhoto(change: suspend () -> Outcome<Unit>?) {
        if (_state.value.changingPhoto || _state.value.saving) return
        _state.update { it.copy(changingPhoto = true, unreadablePhoto = false, error = null) }
        viewModelScope.launch {
            val error = (change() as? Outcome.Failure)?.error
            _state.update { it.copy(changingPhoto = false, error = error) }
        }
    }

    private companion object {
        const val AVATAR_SIDE = 1080
    }
}

private fun Account.toForm() = ProfileForm(displayName, username, bio, website, location, isPrivate)

/** The server's limits, so nothing typed is refused for its length. */
private fun ProfileForm.limited() = copy(
    displayName = displayName.take(50),
    username = username.lowercase().filterNot { it.isWhitespace() }.take(30),
    bio = bio.take(150),
    website = website.take(190),
    location = location.take(80),
)

/** Only what's different, or `null` when nothing is. */
internal fun ProfileForm.changesFrom(saved: Account): ProfileChanges? {
    val link = website.trim().let { if (it.isEmpty() || "://" in it) it else "https://$it" }
    return ProfileChanges(
        username = username.takeIf { it != saved.username },
        displayName = displayName.trim().takeIf { it != saved.displayName },
        bio = bio.trim().takeIf { it != saved.bio },
        website = link.takeIf { it != saved.website },
        location = location.trim().takeIf { it != saved.location },
        isPrivate = isPrivate.takeIf { it != saved.isPrivate },
    ).takeIf { it != ProfileChanges() }
}
