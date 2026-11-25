package com.sbdev.project.wishvault.api.plugins

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import org.slf4j.event.Level
import java.util.UUID

private val REQUEST_ID_PATTERN = Regex("^[A-Za-z0-9._-]{1,64}$")

/**
 * Gives every request a correlation ID: the caller's `X-Request-Id` if it looks safe, otherwise a
 * new UUID. It is echoed in the response header, added to every log line, and included in
 * problem responses.
 */
fun Application.configureCallLogging() {
    install(CallId) {
        retrieveFromHeader(HttpHeaders.XRequestId)
        generate { UUID.randomUUID().toString() }
        verify { REQUEST_ID_PATTERN.matches(it) }
        replyToHeader(HttpHeaders.XRequestId)
    }
    install(CallLogging) {
        level = Level.INFO
        callIdMdc("requestId")
        // Health checks run every few seconds; logging them would drown everything else.
        filter { !it.request.path().startsWith("/health") }
        format { call ->
            "${call.request.httpMethod.value} ${call.request.path()} -> ${call.response.status()?.value}"
        }
    }
}
