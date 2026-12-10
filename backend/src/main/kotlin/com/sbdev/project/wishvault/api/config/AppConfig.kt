package com.sbdev.project.wishvault.api.config

import java.io.File
import java.net.URI
import java.net.URLDecoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Server settings, read from environment variables so nothing secret lives in the repo. */
data class AppConfig(
    val port: Int,
    val database: DatabaseConfig,
    /** Null only in tests that don't exercise sign-in; [fromEnv] always sets it. */
    val firebase: FirebaseConfig? = null,
    /** True when a proxy (the host's load balancer) sits in front; see ProtectionConfig. */
    val behindProxy: Boolean = false,
    /** Build identifier (`APP_VERSION`, set by the Docker image); reported by `/health/live`. */
    val version: String? = null,
    /** Secret of the scheduled jobs endpoint; null disables it (see CronConfig). */
    val cron: CronConfig? = null,
    val sweep: SweepConfig = SweepConfig(),
    /** Shown on the public privacy and account-deletion pages (`CONTACT_EMAIL`). */
    val contactEmail: String? = null,
) {
    companion object {
        const val DEFAULT_PORT = 8080

        fun fromEnv(env: Map<String, String> = System.getenv()): AppConfig {
            val databaseUrl = env["DATABASE_URL"]?.takeIf { it.isNotBlank() }
                ?: error("DATABASE_URL is not set")
            return AppConfig(
                port = env["PORT"]?.toIntOrNull() ?: DEFAULT_PORT,
                database = DatabaseConfig.fromUrl(
                    url = databaseUrl,
                    user = env["DATABASE_USER"],
                    password = env["DATABASE_PASSWORD"],
                    maxPoolSize = env["DATABASE_POOL_SIZE"]?.toIntOrNull() ?: DatabaseConfig.DEFAULT_POOL_SIZE,
                ),
                firebase = FirebaseConfig.fromEnv(env),
                behindProxy = env["BEHIND_PROXY"].toBoolean(),
                version = env["APP_VERSION"]?.takeIf { it.isNotBlank() },
                cron = CronConfig.fromEnv(env),
                sweep = SweepConfig.fromEnv(env),
                contactEmail = env["CONTACT_EMAIL"]?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * The Firebase service-account key (JSON), used to verify sign-in tokens and, later, to send
 * push notifications.
 */
class FirebaseConfig(
    val serviceAccountJson: String,
    /** When set, the key must belong to this Firebase project. */
    val expectedProjectId: String? = null,
) {
    override fun toString() = "FirebaseConfig(expectedProjectId=$expectedProjectId)"

    companion object {
        /**
         * Reads the key from `FIREBASE_SERVICE_ACCOUNT_JSON` (the JSON itself, as stored in the
         * host's secrets) or, for local runs, from the file named by
         * `GOOGLE_APPLICATION_CREDENTIALS`.
         */
        fun fromEnv(env: Map<String, String>): FirebaseConfig {
            val json = env["FIREBASE_SERVICE_ACCOUNT_JSON"]?.takeIf { it.isNotBlank() }
                ?: env["GOOGLE_APPLICATION_CREDENTIALS"]?.takeIf { it.isNotBlank() }?.let { path ->
                    File(path).takeIf { it.isFile }?.readText()
                        ?: error("GOOGLE_APPLICATION_CREDENTIALS points to a missing file: $path")
                }
                ?: error("Set FIREBASE_SERVICE_ACCOUNT_JSON (or GOOGLE_APPLICATION_CREDENTIALS) to the Firebase service-account key")
            return FirebaseConfig(json, env["FIREBASE_PROJECT_ID"]?.takeIf { it.isNotBlank() })
        }
    }
}

/**
 * Shared secret the scheduled workflow sends as `X-Cron-Secret` to start a price sweep
 * (`CRON_SECRET`; the same value is a GitHub Actions secret). Unset means the jobs endpoint is off.
 */
class CronConfig(val secret: String) {
    init {
        require(secret.length >= MIN_LENGTH) { "CRON_SECRET must be at least $MIN_LENGTH characters" }
    }

    override fun toString() = "CronConfig(secret=***)"

    companion object {
        const val MIN_LENGTH = 32

        fun fromEnv(env: Map<String, String>): CronConfig? =
            env["CRON_SECRET"]?.trim()?.takeIf { it.isNotEmpty() }?.let(::CronConfig)
    }
}

/** How the price sweep paces itself. */
data class SweepConfig(
    /**
     * An item is checked again once this long has passed since its last check. Keep it a little
     * under the interval of the sweep workflow (.github/workflows/sweep.yml, now daily), so a
     * late-starting run still checks everything; lower it when the workflow runs more often.
     */
    val recheckAfter: Duration = DEFAULT_RECHECK_HOURS.hours,
    /** Items claimed per database round trip. */
    val batchSize: Int = 25,
    /** Upper bound per run, so one sweep can't run for hours. */
    val maxItemsPerRun: Int = 2_000,
    /** Product pages loading at the same time. */
    val concurrency: Int = 3,
    /** Random pause before each page request, so requests don't arrive in a steady beat. */
    val pause: ClosedRange<Duration> = 1500.milliseconds..4.seconds,
    /** How long a store is left alone after a bot check; doubles for each block in a row. */
    val storeBackoff: Duration = 10.minutes,
    val maxStoreBackoff: Duration = 2.hours,
    /** Longest a failing link is held back (see SweepRepository.recordCheck). */
    val maxHoldBack: Duration = 30.days,
    /** A run still marked running after this long is taken to have died; its key may run again. */
    val abandonedAfter: Duration = 3.hours,
) {
    companion object {
        const val DEFAULT_RECHECK_HOURS = 20

        /** `PRICE_RECHECK_HOURS` (whole hours, at least 1) overrides [recheckAfter]. */
        fun fromEnv(env: Map<String, String>): SweepConfig {
            val hours = env["PRICE_RECHECK_HOURS"]?.trim()?.takeIf { it.isNotEmpty() }?.let {
                requireNotNull(it.toIntOrNull()?.takeIf { h -> h >= 1 }) { "PRICE_RECHECK_HOURS must be a whole number of hours, at least 1" }
            }
            return SweepConfig(recheckAfter = (hours ?: DEFAULT_RECHECK_HOURS).hours)
        }
    }
}

data class DatabaseConfig(
    val jdbcUrl: String,
    val user: String?,
    val password: String?,
    val maxPoolSize: Int = DEFAULT_POOL_SIZE,
) {
    override fun toString() = "DatabaseConfig(jdbcUrl=$jdbcUrl, user=$user, maxPoolSize=$maxPoolSize)"

    companion object {
        /** Fits within the connection limits of Neon's free tier. */
        const val DEFAULT_POOL_SIZE = 5

        /**
         * Accepts either a JDBC URL or the `postgresql://user:password@host/db?sslmode=require`
         * connection string the Neon console shows. Credentials passed separately win over those
         * in the URL.
         */
        fun fromUrl(url: String, user: String? = null, password: String? = null, maxPoolSize: Int = DEFAULT_POOL_SIZE): DatabaseConfig {
            if (url.startsWith("jdbc:")) return DatabaseConfig(url, user, password, maxPoolSize)

            val uri = URI(url)
            require(uri.scheme == "postgres" || uri.scheme == "postgresql") { "Unsupported database URL scheme: ${uri.scheme}" }
            val (urlUser, urlPassword) = uri.rawUserInfo?.split(':', limit = 2)
                ?.map { URLDecoder.decode(it, Charsets.UTF_8) }
                .let { it?.getOrNull(0) to it?.getOrNull(1) }
            val hostPort = if (uri.port == -1) uri.host else "${uri.host}:${uri.port}"
            // pgjdbc spells libpq's channel_binding option as channelBinding.
            val query = uri.rawQuery?.split('&')
                ?.filter { it.isNotEmpty() }
                ?.joinToString("&") { if (it.startsWith("channel_binding=")) "channelBinding=" + it.substringAfter('=') else it }
                ?.let { "?$it" }
                .orEmpty()
            return DatabaseConfig(
                jdbcUrl = "jdbc:postgresql://$hostPort${uri.rawPath}$query",
                user = user ?: urlUser,
                password = password ?: urlPassword,
                maxPoolSize = maxPoolSize,
            )
        }
    }
}
