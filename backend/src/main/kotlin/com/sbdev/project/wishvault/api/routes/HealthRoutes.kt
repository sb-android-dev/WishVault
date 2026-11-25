package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.plugins.respondProblem
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.sql.DataSource

@Serializable
data class HealthStatus(
    val status: String,
    /** Build that is running (the git commit in deployed images), so a deploy can be verified. */
    val version: String? = null,
)

/** Whether the server can do useful work, i.e. whether its dependencies are reachable. */
fun interface ReadinessCheck {
    suspend fun isReady(): Boolean
}

/** Ready when the database answers `SELECT 1`. */
class DatabaseReadinessCheck(private val dataSource: DataSource) : ReadinessCheck {
    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            dataSource.connection.use { connection ->
                connection.createStatement().use { it.execute("SELECT 1") }
            }
        }.isSuccess
    }
}

/**
 * - `GET /health/live`: the process is up (no dependencies checked, never rate limited). Point
 *   the host's health check here: probing `/ready` instead would keep Neon from ever suspending.
 * - `GET /health/ready`: the database is reachable; `503` otherwise.
 */
fun Route.healthRoutes(readiness: ReadinessCheck, version: String? = null) {
    route("/health") {
        get("/live") {
            call.respond(HealthStatus("UP", version))
        }
        // Counts against the per-IP rate limit: each call queries the database, which wakes Neon.
        get("/ready") {
            if (readiness.isReady()) {
                call.respond(HealthStatus("UP"))
            } else {
                call.respondProblem(HttpStatusCode.ServiceUnavailable, "Database is unreachable")
            }
        }
    }
}
