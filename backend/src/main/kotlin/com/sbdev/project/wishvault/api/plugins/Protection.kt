package com.sbdev.project.wishvault.api.plugins

import com.sbdev.project.wishvault.api.auth.FirebaseUserPrincipal
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.principal
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.path
import io.ktor.server.routing.Route
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Request budgets. Tests shrink them; production uses the defaults. */
data class ProtectionConfig(
    /** Per signed-in user. High enough for a first sync that uploads every item one by one. */
    val userRequests: Int = 600,
    /** Per client IP, signed in or not; many users can share one carrier IP. */
    val ipRequests: Int = 1_200,
    val period: Duration = 1.minutes,
    /** Largest request body. The biggest valid item is about 25 KB. */
    val maxBodyBytes: Long = 64 * 1024,
    /**
     * Trust the last `X-Forwarded-For` hop as the client IP. Only for deployments behind a proxy
     * that appends it (all the hosts we target); otherwise clients could fake their IP.
     */
    val behindProxy: Boolean = false,
)

val USER_LIMIT = RateLimitName("user")

const val LIVENESS_PATH = "/health/live"

/**
 * Body-size limit and a per-IP rate limit for every request, plus the per-user limiter applied by
 * [userRateLimited]. Over-limit requests get `429` with `Retry-After` (see StatusPages).
 */
fun Application.configureProtection(config: ProtectionConfig) {
    if (config.behindProxy) {
        install(XForwardedHeaders) { useLastProxy() }
    }
    install(RequestBodyLimit) {
        bodyLimit { config.maxBodyBytes }
    }
    install(RateLimit) {
        // Global, so it counts every request before routing and authentication run: floods of
        // bad tokens or unknown paths use up the budget too. Liveness probes are free.
        global {
            rateLimiter(limit = config.ipRequests, refillPeriod = config.period)
            requestKey { call -> call.request.origin.remoteHost }
            requestWeight { call, _ -> if (call.request.path() == LIVENESS_PATH) 0 else 1 }
        }
        register(USER_LIMIT) {
            rateLimiter(limit = config.userRequests, refillPeriod = config.period)
            requestKey { call -> call.principal<FirebaseUserPrincipal>()?.uid ?: "anonymous" }
        }
    }
}

/** Must be nested inside `authenticate`, so the user is known. */
fun Route.userRateLimited(build: Route.() -> Unit): Route = rateLimit(USER_LIMIT, build)
