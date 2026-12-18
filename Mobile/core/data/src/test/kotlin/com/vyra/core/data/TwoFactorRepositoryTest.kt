package com.vyra.core.data

import com.squareup.moshi.Moshi
import com.vyra.core.common.Outcome
import com.vyra.core.common.Tokens
import com.vyra.core.network.ApiCaller
import com.vyra.core.network.RecoveryCodesDto
import com.vyra.core.network.TwoFactorApi
import com.vyra.core.network.TwoFactorCodeDto
import com.vyra.core.network.TwoFactorConfirmedDto
import com.vyra.core.network.TwoFactorDisableDto
import com.vyra.core.network.TwoFactorPasswordDto
import com.vyra.core.network.TwoFactorSetupDto
import com.vyra.core.network.TwoFactorStatusDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeTwoFactorApi : TwoFactorApi {
    var code: String? = null
    override suspend fun status() = TwoFactorStatusDto(enabled = false, required = false, recoveryCodesLeft = 0)
    override suspend fun setUp(body: TwoFactorPasswordDto) = TwoFactorSetupDto("KEY", "otpauth://totp/VYRA")
    override suspend fun confirm(body: TwoFactorCodeDto) =
        TwoFactorConfirmedDto(listOf("one"), "new-access", "new-refresh").also { code = body.code }
    override suspend fun disable(body: TwoFactorDisableDto) = Unit
    override suspend fun newRecoveryCodes(body: TwoFactorCodeDto) = RecoveryCodesDto(listOf("two"))
}

class TwoFactorRepositoryTest {
    @Test fun `turning it on keeps this device signed in with the new tokens`() = runTest {
        val api = FakeTwoFactorApi()
        val tokens = FakeTokens()
        val codes = DefaultTwoFactorRepository(api, ApiCaller(Moshi.Builder().build()), tokens).confirm(" 123456 ")
        assertEquals(listOf("one"), (codes as Outcome.Success).data)
        assertEquals(Tokens("new-access", "new-refresh"), tokens.tokens.value)
        assertEquals("123456", api.code)
    }
}
