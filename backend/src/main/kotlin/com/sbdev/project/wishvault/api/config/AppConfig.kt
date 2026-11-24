package com.sbdev.project.wishvault.api.config

import java.net.URI
import java.net.URLDecoder

/** Server settings, read from environment variables so nothing secret lives in the repo. */
data class AppConfig(
    val port: Int,
    val database: DatabaseConfig,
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
            )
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
