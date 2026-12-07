package com.vyra.feature.auth

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import com.vyra.core.data.AuthRepository
import com.vyra.core.designsystem.ErrorMessage
import com.vyra.core.designsystem.VyraButton
import com.vyra.core.designsystem.VyraTextField
import com.vyra.core.designsystem.text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A link from one of VYRA's emails. */
sealed interface AuthLink {
    data class ResetPassword(val uid: String, val token: String) : AuthLink
    data class ConfirmEmail(val token: String) : AuthLink

    companion object {
        /** `null` for anything that isn't a complete link of ours. [query] reads a query parameter. */
        fun parse(host: String?, path: String?, query: (String) -> String?): AuthLink? {
            if (host != "auth") return null
            val token = query("token")?.takeIf { it.isNotBlank() } ?: return null
            return when (path?.trim('/')) {
                "reset-password" -> query("uid")?.takeIf { it.isNotBlank() }?.let { ResetPassword(it, token) }
                "verify-email" -> ConfirmEmail(token)
                else -> null
            }
        }
    }
}

data class AuthLinkState(
    val password: String = "",
    val loading: Boolean = false,
    val done: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class AuthLinkViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(AuthLinkState())
    val state: StateFlow<AuthLinkState> = _state.asStateFlow()

    fun onPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun submit(link: AuthLink) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val outcome = when (link) {
                is AuthLink.ResetPassword -> auth.setNewPassword(link.uid, link.token, _state.value.password)
                is AuthLink.ConfirmEmail -> auth.confirmEmail(link.token)
            }
            _state.update {
                when (outcome) {
                    is Outcome.Success -> AuthLinkState(done = true)
                    is Outcome.Failure -> it.copy(loading = false, error = outcome.error)
                }
            }
        }
    }

    fun reset() {
        _state.value = AuthLinkState()
    }
}

/** Nothing happens until the person presses the button, so opening a link by accident is harmless. */
@Composable
fun AuthLinkScreen(link: AuthLink, onClose: () -> Unit, viewModel: AuthLinkViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val close = {
        viewModel.reset()
        onClose()
    }
    val isReset = link is AuthLink.ResetPassword
    FormScreen(
        title = stringResource(if (isReset) R.string.new_password_title else R.string.confirm_email_title),
        onBack = close,
    ) {
        if (state.done) {
            Text(stringResource(if (isReset) R.string.new_password_done else R.string.confirm_email_done))
            VyraButton(stringResource(R.string.done), close)
            return@FormScreen
        }
        val fields = (state.error as? AppError.Api)?.fields.orEmpty()
        if (isReset) {
            VyraTextField(
                value = state.password,
                onValueChange = viewModel::onPassword,
                label = stringResource(R.string.new_password_label),
                hint = stringResource(R.string.password_hint),
                error = fields["new_password"],
                password = true,
                autofill = ContentType.NewPassword,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (state.password.length >= 8) viewModel.submit(link) }),
            )
        } else {
            Text(stringResource(R.string.confirm_email_body))
        }
        state.error?.let { error ->
            if ("new_password" !in fields) ErrorMessage(fields["token"] ?: error.text())
        }
        VyraButton(
            text = stringResource(if (isReset) R.string.save_password else R.string.confirm_email),
            onClick = { viewModel.submit(link) },
            enabled = !isReset || state.password.length >= 8,
            loading = state.loading,
        )
    }
}
