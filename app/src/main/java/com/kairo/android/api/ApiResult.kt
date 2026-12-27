package com.kairo.android.api

sealed class ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>()
    data class Failure(
        val code: String,
        val message: String,
        val httpStatus: Int? = null
    ) : ApiResult<Nothing>()
}
