package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.config.CronConfig
import com.sbdev.project.wishvault.api.jobs.SweepLauncher
import com.sbdev.project.wishvault.api.plugins.respondProblem
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable
import java.security.MessageDigest

const val CRON_SECRET_HEADER = "X-Cron-Secret"
const val IDEMPOTENCY_KEY_HEADER = "Idempotency-Key"

private val idempotencyKeyFormat = Regex("[A-Za-z0-9._:-]{1,128}")

@Serializable
data class SweepAccepted(
    val runKey: String,
    /** `STARTED`, or `ALREADY_RUNNING` when a sweep was in progress (this request changes nothing). */
    val status: String,
)

/**
 * `POST /internal/jobs/price-sweep`: called by the scheduled GitHub Actions workflow
 * (`.github/workflows/sweep.yml`) with `X-Cron-Secret` and an `Idempotency-Key` per run attempt.
 * Answers `202 Accepted` at once and sweeps in the background.
 *
 * Without [cron] (no `CRON_SECRET` configured) the endpoint doesn't exist: `404`.
 */
fun Route.jobRoutes(cron: CronConfig?, launcher: SweepLauncher?) {
    route("/internal/jobs") {
        post("/price-sweep") {
            if (cron == null || launcher == null) {
                call.respondProblem(HttpStatusCode.NotFound)
                return@post
            }
            val given = call.request.headers[CRON_SECRET_HEADER]
            if (given == null || !MessageDigest.isEqual(given.toByteArray(), cron.secret.toByteArray())) {
                call.respondProblem(HttpStatusCode.Forbidden, "Missing or wrong $CRON_SECRET_HEADER")
                return@post
            }
            val key = call.request.headers[IDEMPOTENCY_KEY_HEADER]
            if (key == null || !idempotencyKeyFormat.matches(key)) {
                call.respondProblem(
                    HttpStatusCode.BadRequest,
                    "$IDEMPOTENCY_KEY_HEADER is required: 1-128 letters, digits or . _ : -",
                )
                return@post
            }
            val start = launcher.start(key)
            call.respond(HttpStatusCode.Accepted, SweepAccepted(key, start.name))
        }
    }
}
