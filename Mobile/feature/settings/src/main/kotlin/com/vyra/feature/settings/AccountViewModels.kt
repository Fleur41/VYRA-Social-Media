package com.vyra.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.CurrentLegalDocument
import com.vyra.core.data.DataExport
import com.vyra.core.data.DeviceDetails
import com.vyra.core.data.ProblemCategory
import com.vyra.core.data.ProblemReport
import com.vyra.core.data.SecurityEvent
import com.vyra.core.data.SettingsRepository
import com.vyra.core.data.SignedInDevice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object DevicesRoute

@Serializable
data object SecurityActivityRoute

@Serializable
data object PasswordRoute

@Serializable
data object DeleteAccountRoute

@Serializable
data object DataExportRoute

@Serializable
data object LegalRoute

@Serializable
data object ReportProblemRoute

@Serializable
data object ProblemsRoute

/** The server's message for one field, when that's what it refused. */
internal fun AppError?.field(name: String): String? = (this as? AppError.Api)?.fields?.get(name)

/** An error that isn't about one of the [fields] shown. */
internal fun AppError?.general(vararg fields: String): AppError? =
    this?.takeUnless { it is AppError.Api && it.fields.keys.any { key -> key in fields } }

data class DevicesState(
    val devices: List<SignedInDevice>? = null,
    val loading: Boolean = true,
    val error: AppError? = null,
)

@HiltViewModel
class DevicesViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(DevicesState())
    val state: StateFlow<DevicesState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            when (val result = settings.devices()) {
                is Outcome.Success -> _state.value = DevicesState(result.data, loading = false)
                is Outcome.Failure -> _state.update { it.copy(loading = false, error = result.error) }
            }
        }
    }

    fun signOut(device: SignedInDevice) {
        viewModelScope.launch {
            when (val result = settings.signOutDevice(device.id)) {
                is Outcome.Success -> _state.update { state -> state.copy(devices = state.devices?.filterNot { it.id == device.id }) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    /** The app shows the welcome screen by itself once this device is signed out too. */
    fun signOutEverywhere() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            (settings.signOutEverywhere() as? Outcome.Failure)?.let { failed -> _state.update { it.copy(loading = false, error = failed.error) } }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

@HiltViewModel
class SecurityActivityViewModel @Inject constructor(settings: SettingsRepository) : ViewModel() {
    val events: Flow<PagingData<SecurityEvent>> = settings.securityEvents().cachedIn(viewModelScope)
}

data class PasswordState(
    /** `null` until known; accounts made with Google set their first one without a current password. */
    val hasPassword: Boolean? = null,
    val current: String = "",
    val new: String = "",
    val saving: Boolean = false,
    val error: AppError? = null,
    val done: Boolean = false,
) {
    val canSave get() = !saving && hasPassword != null && new.isNotEmpty() && (hasPassword == false || current.isNotEmpty())
}

@HiltViewModel
class PasswordViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(PasswordState())
    val state: StateFlow<PasswordState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            when (val result = settings.hasPassword()) {
                is Outcome.Success -> _state.update { it.copy(hasPassword = result.data) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun onCurrent(value: String) = _state.update { it.copy(current = value, error = null) }

    fun onNew(value: String) = _state.update { it.copy(new = value, error = null) }

    fun save() {
        val form = _state.value
        if (!form.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = settings.changePassword(form.current.takeIf { form.hasPassword == true }, form.new)
            _state.update {
                when (result) {
                    is Outcome.Success -> PasswordState(hasPassword = true, done = true)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }
}

data class DeleteAccountState(
    val hasPassword: Boolean? = null,
    val password: String = "",
    val deleting: Boolean = false,
    val error: AppError? = null,
) {
    val canDelete get() = !deleting && hasPassword == true && password.isNotEmpty()
}

@HiltViewModel
class DeleteAccountViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(DeleteAccountState())
    val state: StateFlow<DeleteAccountState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            when (val result = settings.hasPassword()) {
                is Outcome.Success -> _state.update { it.copy(hasPassword = result.data) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    /** Once it's gone, the app shows the welcome screen by itself. */
    fun delete() {
        val form = _state.value
        if (!form.canDelete) return
        _state.update { it.copy(deleting = true, error = null) }
        viewModelScope.launch {
            (settings.deleteAccount(form.password) as? Outcome.Failure)?.let { failed ->
                _state.update { it.copy(deleting = false, error = failed.error) }
            }
        }
    }
}

data class DataExportState(
    val loaded: Boolean = false,
    val hasPassword: Boolean? = null,
    val latest: DataExport? = null,
    val password: String = "",
    val requesting: Boolean = false,
    val error: AppError? = null,
) {
    val canRequest get() = !requesting && hasPassword == true && password.isNotEmpty()
}

@HiltViewModel
class DataExportViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(DataExportState())
    val state: StateFlow<DataExportState> = _state.asStateFlow()

    init {
        load()
    }

    /** Also run on return, since a copy becomes ready in the background. */
    fun load() {
        viewModelScope.launch {
            val latest = settings.latestExport()
            val hasPassword = settings.hasPassword()
            _state.update {
                when {
                    latest is Outcome.Failure -> it.copy(error = latest.error)
                    hasPassword is Outcome.Failure -> it.copy(error = hasPassword.error)
                    else -> it.copy(
                        loaded = true,
                        latest = (latest as Outcome.Success).data,
                        hasPassword = (hasPassword as Outcome.Success).data,
                        error = null,
                    )
                }
            }
        }
    }

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun request() {
        val form = _state.value
        if (!form.canRequest) return
        _state.update { it.copy(requesting = true, error = null) }
        viewModelScope.launch {
            val result = settings.requestExport(form.password)
            _state.update {
                when (result) {
                    is Outcome.Success -> it.copy(requesting = false, latest = result.data, password = "")
                    is Outcome.Failure -> it.copy(requesting = false, error = result.error)
                }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

data class LegalState(
    val documents: List<CurrentLegalDocument>? = null,
    val pending: List<CurrentLegalDocument> = emptyList(),
    val error: AppError? = null,
    val accepting: Boolean = false,
)

/** The documents in Settings, and new versions to accept wherever the app is. */
@HiltViewModel
class LegalViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(LegalState())
    val state: StateFlow<LegalState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(error = null) }
        viewModelScope.launch {
            when (val result = settings.legal()) {
                is Outcome.Success -> _state.update { it.copy(documents = result.data.current, pending = result.data.pending) }
                is Outcome.Failure -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun accept() {
        val pending = _state.value.pending
        if (pending.isEmpty() || _state.value.accepting) return
        _state.update { it.copy(accepting = true, error = null) }
        viewModelScope.launch {
            when (val result = settings.acceptLegal(pending.map { it.id })) {
                is Outcome.Success -> _state.update { it.copy(accepting = false, pending = emptyList()) }
                is Outcome.Failure -> _state.update { it.copy(accepting = false, error = result.error) }
            }
        }
    }
}

data class ProblemState(
    val category: ProblemCategory? = null,
    val description: String = "",
    val sending: Boolean = false,
    val error: AppError? = null,
    val sent: Boolean = false,
) {
    val canSend get() = !sending && category != null && description.trim().length >= MIN_DESCRIPTION

    internal companion object {
        /** As on the server. */
        const val MIN_DESCRIPTION = 10
        const val MAX_DESCRIPTION = 2000
    }
}

@HiltViewModel
class ProblemViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(ProblemState())
    val state: StateFlow<ProblemState> = _state.asStateFlow()

    val reports: Flow<PagingData<ProblemReport>> = settings.problems().cachedIn(viewModelScope)

    fun onCategory(value: ProblemCategory) = _state.update { it.copy(category = value, error = null) }

    fun onDescription(value: String) =
        _state.update { it.copy(description = value.take(ProblemState.MAX_DESCRIPTION), error = null) }

    fun send(device: DeviceDetails) {
        val form = _state.value
        val category = form.category
        if (!form.canSend || category == null) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            val result = settings.reportProblem(category, form.description, device)
            _state.update {
                when (result) {
                    is Outcome.Success -> ProblemState(sent = true)
                    is Outcome.Failure -> it.copy(sending = false, error = result.error)
                }
            }
        }
    }
}
