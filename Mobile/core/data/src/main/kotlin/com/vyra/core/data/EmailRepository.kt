package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.EmailApi
import com.vyra.core.network.EmailChangeDto
import com.vyra.core.network.EmailStateDto
import javax.inject.Inject

data class EmailState(
    val email: String,
    val isConfirmed: Boolean,
    /** A new address that takes over once the link sent to it is opened. */
    val pending: String?,
)

interface EmailRepository {
    suspend fun load(): Outcome<EmailState>

    /** Nothing changes until the link sent to [email] is opened. */
    suspend fun change(email: String, password: String): Outcome<EmailState>
    suspend fun cancelChange(): Outcome<Unit>
    suspend fun resendChange(): Outcome<EmailState>

    /** Sends a link that confirms the current address. */
    suspend fun sendConfirmation(): Outcome<Unit>
}

internal class DefaultEmailRepository @Inject constructor(
    private val api: EmailApi,
    private val caller: ApiCaller,
) : EmailRepository {
    override suspend fun load() = caller.call { api.email() }.map { it.toState() }

    override suspend fun change(email: String, password: String) =
        caller.call { api.change(EmailChangeDto(email.trim(), password)) }.map { it.toState() }

    override suspend fun cancelChange() = caller.call { api.cancelChange() }

    override suspend fun resendChange() = caller.call { api.resendChange() }.map { it.toState() }

    override suspend fun sendConfirmation() = caller.call { api.sendConfirmation() }
}

private fun EmailStateDto.toState() = EmailState(email, emailVerified, pending?.email)
