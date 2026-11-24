package com.sbdev.project.wishvault.api.config

import com.sbdev.project.wishvault.api.routes.DatabaseReadinessCheck
import com.sbdev.project.wishvault.api.routes.ReadinessCheck
import com.zaxxer.hikari.HikariDataSource
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.dsl.onClose
import javax.sql.DataSource

/** Production wiring: a pooled, migrated PostgreSQL database. */
fun appModule(config: AppConfig) = module {
    single { config }
    single { DatabaseFactory.createDataSource(config.database) }
        .onClose { it?.close() }
        .bind<DataSource>()
    single<Database>(createdAtStart = true) {
        val dataSource = get<HikariDataSource>()
        DatabaseFactory.migrate(dataSource)
        DatabaseFactory.connect(dataSource)
    }
    single<ReadinessCheck> { DatabaseReadinessCheck(get()) }
}
