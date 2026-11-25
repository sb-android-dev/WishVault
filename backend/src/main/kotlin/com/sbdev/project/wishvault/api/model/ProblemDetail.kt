package com.sbdev.project.wishvault.api.model

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

/** RFC 9457 (formerly 7807) error body, sent as `application/problem+json`. */
@Serializable
data class ProblemDetail(
    val type: String = "about:blank",
    val title: String,
    val status: Int,
    val detail: String? = null,
    val instance: String? = null,
    /** Matches the `X-Request-Id` response header, so a report can be traced in the logs. */
    val requestId: String? = null,
) {
    companion object {
        val ContentType: ContentType = ContentType("application", "problem+json")
    }
}

/** Thrown from routes and services to send a specific error status to the client. */
open class ApiException(
    val status: HttpStatusCode,
    override val message: String,
    val type: String = "about:blank",
) : RuntimeException(message)

class NotFoundException(message: String = "Resource not found") : ApiException(HttpStatusCode.NotFound, message)
