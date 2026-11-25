package com.sbdev.project.wishvault.api.config

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import javax.sql.DataSource

object DatabaseFactory {

    /**
     * Connection pool tuned for Neon, which suspends its compute after 5 minutes without
     * database activity. Idle connections are closed after a minute and never pinged, so a quiet
     * server lets Neon suspend instead of burning compute hours. The first query after a pause
     * then waits while the database wakes up (usually well under a second).
     */
    fun createDataSource(config: DatabaseConfig): HikariDataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            config.user?.let { username = it }
            config.password?.let { password = it }
            maximumPoolSize = config.maxPoolSize
            minimumIdle = 0 // keep no connection open when idle
            keepaliveTime = 0 // Hikari pings idle connections every 2 min by default; that keeps Neon awake
            idleTimeout = 60_000
            connectionTimeout = 10_000 // long enough for a Neon cold start
            maxLifetime = 1_800_000
            leakDetectionThreshold = 15_000
            poolName = "wishvault-db"
            // Don't fail at boot if the database is still waking up; requests will wait instead.
            initializationFailTimeout = -1
        }
    )

    /** Applies pending migrations from `resources/db/migration`. */
    fun migrate(dataSource: DataSource) {
        Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .load()
            .migrate()
    }

    fun connect(dataSource: DataSource): Database = Database.connect(dataSource)
}
