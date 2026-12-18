package com.vyra.core.data

import com.vyra.core.common.Outcome
import com.vyra.core.common.TokenStore
import com.vyra.core.common.Tokens
import com.vyra.core.common.map
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.TwoFactorApi
import com.vyra.core.network.TwoFactorCodeDto
import com.vyra.core.network.TwoFactorDisableDto
import com.vyra.core.network.TwoFactorPasswordDto
import javax.inject.Inject

data class TwoFactorStatus(val enabled: Boolean, val required: Boolean, val recoveryCodesLeft: Int)

/** What an authenticator app needs: [uri] opens one on this phone, [key] is typed in by hand. */
data class TwoFactorSetup(val key: String, val uri: String)

interface TwoFactorRepository {
    suspend fun status(): Outcome<TwoFactorStatus>

    /** Nothing is on until [confirm]. Asking again makes the last key useless. */
    suspend fun setUp(password: String): Outcome<TwoFactorSetup>

    /** Turns it on and returns the recovery codes, which the server never shows again. */
    suspend fun confirm(code: String): Outcome<List<String>>

    /** [code] can be a recovery code. */
    suspend fun turnOff(password: String, code: String): Outcome<Unit>

    /** The old codes stop working. [code] must come from the authenticator app. */
    suspend fun newRecoveryCodes(code: String): Outcome<List<String>>
}

internal class DefaultTwoFactorRepository @Inject constructor(
    private val api: TwoFactorApi,
    private val caller: ApiCaller,
    private val tokenStore: TokenStore,
) : TwoFactorRepository {

    override suspend fun status() = caller.call { api.status() }.map { TwoFactorStatus(it.enabled, it.required, it.recoveryCodesLeft) }

    override suspend fun setUp(password: String) =
        caller.call { api.setUp(TwoFactorPasswordDto(password)) }.map { TwoFactorSetup(it.secret, it.otpauthUri) }

    override suspend fun confirm(code: String): Outcome<List<String>> {
        val old = tokenStore.current()
        return caller.call { api.confirm(TwoFactorCodeDto(code.trim())) }.map { confirmed ->
            // The new tokens count as two-factor, which staff tools ask for.
            val fresh = Tokens(confirmed.access, confirmed.refresh)
            if (old == null || !tokenStore.replace(old, fresh)) tokenStore.save(fresh)
            confirmed.recoveryCodes
        }
    }

    override suspend fun turnOff(password: String, code: String) =
        caller.call { api.disable(TwoFactorDisableDto(password, code.trim())) }

    override suspend fun newRecoveryCodes(code: String) =
        caller.call { api.newRecoveryCodes(TwoFactorCodeDto(code.trim())) }.map { it.recoveryCodes }
}
