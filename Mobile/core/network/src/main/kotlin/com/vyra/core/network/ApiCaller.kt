package com.vyra.core.network

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.vyra.core.common.AppError
import com.vyra.core.common.Outcome
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

/** Runs an API call and turns every failure into an [AppError]. Cancellation passes through. */
class ApiCaller @Inject constructor(moshi: Moshi) {
    private val json = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    suspend fun <T> call(block: suspend () -> T): Outcome<T> = try {
        Outcome.Success(block())
    } catch (e: HttpException) {
        Outcome.Failure(parse(e.code(), e.response()?.errorBody()?.string().orEmpty()))
    } catch (_: JsonDataException) {
        Outcome.Failure(AppError.Unexpected)
    } catch (_: IOException) {
        Outcome.Failure(AppError.Offline)
    }

    internal fun parse(status: Int, body: String): AppError {
        val error = try {
            json.fromJson(body)?.get("error") as? Map<*, *>
        } catch (_: IOException) {
            null
        } catch (_: JsonDataException) {
            null
        } ?: return AppError.Unexpected

        val details = (error["details"] as? Map<*, *>).orEmpty().mapKeys { it.key.toString() }
        val code = error["code"] as? String ?: "error"
        val fields = if (code == "validation_error") {
            details.mapNotNull { (name, value) -> firstText(value)?.let { name to it } }.toMap()
        } else {
            emptyMap()
        }
        // Problems with the request as a whole, such as a wrong password, replace the generic message.
        val general = GENERAL_KEYS.firstNotNullOfOrNull(fields::get)
        return AppError.Api(
            status = status,
            code = code,
            message = general ?: error["message"] as? String ?: "",
            fields = fields - GENERAL_KEYS,
            details = details,
        )
    }

    private fun firstText(value: Any?): String? = when (value) {
        is String -> value
        is List<*> -> value.firstNotNullOfOrNull(::firstText)
        else -> null
    }

    private companion object {
        val GENERAL_KEYS = setOf("detail", "non_field_errors")
    }
}
