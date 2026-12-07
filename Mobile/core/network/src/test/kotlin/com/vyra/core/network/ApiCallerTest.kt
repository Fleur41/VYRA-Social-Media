package com.vyra.core.network

import com.squareup.moshi.Moshi
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ApiCallerTest {
    private val caller = ApiCaller(Moshi.Builder().build())

    @Test fun `field errors are kept by field`() {
        val error = caller.parse(
            400,
            """{"error":{"code":"validation_error","message":"One or more fields are invalid.",
               "details":{"username":["This username is taken."],"email":["Bad email.","Other"]}}}""",
        ) as AppError.Api
        assertEquals(mapOf("username" to "This username is taken.", "email" to "Bad email."), error.fields)
    }

    @Test fun `a wrong password becomes the message`() {
        val error = caller.parse(
            400,
            """{"error":{"code":"validation_error","message":"One or more fields are invalid.",
               "details":{"detail":["Invalid login or password."]}}}""",
        ) as AppError.Api
        assertEquals("Invalid login or password.", error.message)
        assertTrue(error.fields.isEmpty())
    }

    @Test fun `other errors keep their details`() {
        val error = caller.parse(
            401,
            """{"error":{"code":"two_factor_required","message":"Enter the code.",
               "details":{"challenge":"abc","expires_in":300}}}""",
        ) as AppError.Api
        assertEquals("two_factor_required", error.code)
        assertEquals("abc", error.details["challenge"])
        assertTrue(error.fields.isEmpty())
    }

    @Test fun `a page that isn't our format is unexpected`() {
        assertEquals(AppError.Unexpected, caller.parse(502, "<html>Bad gateway</html>"))
        assertEquals(AppError.Unexpected, caller.parse(500, ""))
    }

    @Test fun `no connection is offline`() = runTest {
        assertEquals(Outcome.Failure(AppError.Offline), caller.call { throw IOException() })
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is not an error`() = runTest {
        caller.call { throw CancellationException() }
    }
}
