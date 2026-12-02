package com.sbdev.project.wishvault.api.jobs

import com.sbdev.project.wishvault.api.config.DatabaseFactory
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * A PostgreSQL of its own for sweep tests: a sweep claims every due item in the database, so it
 * must not see the other tests' data. Call [reset] before each test.
 */
object SweepDatabase {
    val postgres: EmbeddedPostgres by lazy {
        EmbeddedPostgres.start().also { pg ->
            DatabaseFactory.migrate(pg.postgresDatabase)
            Runtime.getRuntime().addShutdownHook(Thread { pg.close() })
        }
    }
    val db: Database by lazy { DatabaseFactory.connect(postgres.postgresDatabase) }

    fun reset() = transaction(db) {
        exec("TRUNCATE users, job_runs CASCADE")
        Unit
    }
}
