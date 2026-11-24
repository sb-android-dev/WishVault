package com.sbdev.project.wishvault.api.config

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import javax.sql.DataSource

object DatabaseFactory {

    /**
     * Connection pool tuned for Neon, which suspends its compute when idle: the first connection
     * after a pause can take a few seconds while the database wakes up.
     */
    fun createDataSource(config: DatabaseConfig): HikariDataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            config.user?.let { username = it }
            config.password?.let { password = it }
            maximumPoolSize = config.maxPoolSize
            minimumIdle = 1
            connectionTimeout = 10_000 // long enough for a Neon cold start
            idleTimeout = 300_000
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
