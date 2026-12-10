package com.sbdev.project.wishvault.data.remote

/** Outcome of a WishVault API call: a value, or a typed [ApiError]. */
sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

/**
 * Why an API call failed, grouped by what the caller should do about it. [requestId] (when the
 * server sent one) matches the backend logs.
 */
sealed interface ApiError {
    /** No signed-in user, so no token to send. Don't retry until sign-in. */
    data object NotSignedIn : ApiError

    /** No connection, DNS failure, timeout, or the connection dropped. Retry later. */
    data class Network(val cause: Throwable) : ApiError

    /** 401/403 even after refreshing the token: the session is no longer valid. */
    data class Unauthorized(val detail: String?, val requestId: String?) : ApiError

    /** 410: the account was deleted (on another phone); this phone should sign out and clear. */
    data class AccountDeleted(val requestId: String?) : ApiError

    /** 404. */
    data class NotFound(val detail: String?, val requestId: String?) : ApiError

    /** 400/409/413/415/422: the request was wrong; retrying the same one won't help. */
    data class Rejected(val status: Int, val detail: String?, val requestId: String?) : ApiError

    /** 429. [retryAfterSeconds] comes from `Retry-After`, if present. */
    data class RateLimited(val retryAfterSeconds: Long?, val requestId: String?) : ApiError

    /** 5xx (including 503 while the server can't verify tokens). Retry later. */
    data class Server(val status: Int, val detail: String?, val requestId: String?) : ApiError

    /** A response the app couldn't understand (e.g. malformed JSON), or another HTTP status. */
    data class Unexpected(val status: Int?, val cause: Throwable?) : ApiError

    /** Whether trying the same request again later may succeed (used by the sync worker). */
    val isRetryable: Boolean
        get() = when (this) {
            is Network, is RateLimited, is Server -> true
            NotSignedIn, is Unauthorized, is AccountDeleted, is NotFound, is Rejected, is Unexpected -> false
        }
}

inline fun <T, R> ApiResult<T>.map(transform: (T) -> R): ApiResult<R> = when (this) {
    is ApiResult.Success -> ApiResult.Success(transform(value))
    is ApiResult.Failure -> this
}

fun <T> ApiResult<T>.getOrNull(): T? = (this as? ApiResult.Success)?.value
