package com.example.data.repository

import kotlinx.coroutines.CancellationException

sealed interface StorageResult<out T> {
    data class Success<T>(val data: T) : StorageResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : StorageResult<Nothing>
}

internal suspend inline fun <T> safeStorageCall(
    crossinline block: suspend () -> T,
): StorageResult<T> = try {
    StorageResult.Success(block())
} catch (ce: CancellationException) {
    throw ce
} catch (t: Throwable) {
    StorageResult.Error(
        message = t.message ?: "Database operation failed",
        cause = t,
    )
}
