package com.sbdev.project.wishvault.api.plugins

import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.ProblemDetail
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.response.respondText
import kotlinx.serialization.json.Json

private val problemJson = Json { explicitNulls = false }

/** Turns every error into an RFC 7807 problem response. */
fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respondProblem(cause.status, cause.message, cause.type)
        }
        exception<PayloadTooLargeException> { call, _ ->
            call.respondProblem(HttpStatusCode.PayloadTooLarge, "The request body is too large")
        }
        exception<BadRequestException> { call, cause ->
            // Covers malformed JSON and missing or invalid parameters.
            call.respondProblem(HttpStatusCode.BadRequest, cause.rootMessage())
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled error on ${call.request.path()}", cause)
            call.respondProblem(HttpStatusCode.InternalServerError, "Something went wrong on our side")
        }
        // Statuses Ktor produces without an exception, such as unknown routes. Routes that want a
        // specific message for one of these should throw ApiException instead of responding.
        status(
            HttpStatusCode.NotFound,
            HttpStatusCode.MethodNotAllowed,
            HttpStatusCode.UnsupportedMediaType,
            HttpStatusCode.PayloadTooLarge,
            HttpStatusCode.TooManyRequests, // the rate limiter has already set Retry-After
        ) { call, status ->
            call.respondProblem(status)
        }
    }
}

suspend fun ApplicationCall.respondProblem(
    status: HttpStatusCode,
    detail: String? = null,
    type: String = "about:blank",
) {
    val body = ProblemDetail(
        type = type,
        title = status.description,
        status = status.value,
        detail = detail,
        instance = request.path(),
        requestId = callId,
    )
    respondText(problemJson.encodeToString(ProblemDetail.serializer(), body), ProblemDetail.ContentType, status)
}

private fun Throwable.rootMessage(): String {
    var current: Throwable = this
    while (current.cause != null && current.cause !== current) current = current.cause!!
    return current.message ?: message ?: "Bad request"
}
