package com.sbdev.project.wishvault.api.config

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.sbdev.project.wishvault.api.auth.FirebaseTokenVerifier
import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.auth.UserProvisioner
import com.sbdev.project.wishvault.api.repository.ExposedUserRepository
import com.sbdev.project.wishvault.api.repository.UserRepository
import com.sbdev.project.wishvault.api.routes.DatabaseReadinessCheck
import com.sbdev.project.wishvault.api.routes.ReadinessCheck
import com.zaxxer.hikari.HikariDataSource
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.dsl.onClose
import javax.sql.DataSource

/**
 * Production wiring: a pooled, migrated PostgreSQL database and, when [AppConfig.firebase] is set,
 * Firebase token verification. Tests without Firebase supply their own [TokenVerifier].
 */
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
    single<UserRepository> { ExposedUserRepository(get()) }
    single { UserProvisioner(get()) }

    config.firebase?.let { firebase ->
        single<FirebaseApp>(createdAtStart = true) { FirebaseAdmin.initialize(firebase) }
            .onClose { it?.delete() }
        single<TokenVerifier> { FirebaseTokenVerifier(FirebaseAuth.getInstance(get())) }
    }
}
