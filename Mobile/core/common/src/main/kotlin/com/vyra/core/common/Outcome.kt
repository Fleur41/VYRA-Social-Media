package com.vyra.core.common

/** The result of something that can fail in ways the UI has to explain. */
sealed interface Outcome<out T> {
    data class Success<T>(val data: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}

sealed interface AppError {
    /** The server couldn't be reached. */
    data object Offline : AppError

    /** The server answered with VYRA's error format. */
    data class Api(
        val status: Int,
        val code: String,
        val message: String,
        /** First message for each invalid field, by the API's field name. */
        val fields: Map<String, String> = emptyMap(),
        val details: Map<String, Any?> = emptyMap(),
    ) : AppError

    /** A bug or an answer the app doesn't understand. */
    data object Unexpected : AppError
}

/** Carries an [AppError] through APIs that only accept exceptions, such as Paging. */
class AppException(val error: AppError) : Exception(error.toString())

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Success -> Outcome.Success(transform(data))
    is Outcome.Failure -> this
}
