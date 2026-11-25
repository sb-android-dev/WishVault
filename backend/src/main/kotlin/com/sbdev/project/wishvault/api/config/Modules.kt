package com.sbdev.project.wishvault.api.config

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.sbdev.project.wishvault.api.auth.AccountDeletion
import com.sbdev.project.wishvault.api.auth.FirebaseIdentityProvider
import com.sbdev.project.wishvault.api.auth.FirebaseTokenVerifier
import com.sbdev.project.wishvault.api.auth.IdentityProvider
import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.auth.UserProvisioner
import com.sbdev.project.wishvault.api.plugins.ProtectionConfig
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.repository.ExposedUserRepository
import com.sbdev.project.wishvault.api.repository.SyncRepository
import com.sbdev.project.wishvault.api.repository.SyncValidator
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
 * Firebase token verification and account deletion. Tests without Firebase supply their own
 * [TokenVerifier] and [IdentityProvider].
 */
fun appModule(config: AppConfig) = module {
    single { config }
    single { ProtectionConfig(behindProxy = config.behindProxy) }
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
    single { SyncRepository(get()) }
    single { SyncValidator() }
    single { DeviceRepository(get()) }
    single { AccountDeletion(get(), get(), get()) }

    config.firebase?.let { firebase ->
        single<FirebaseApp>(createdAtStart = true) { FirebaseAdmin.initialize(firebase) }
            .onClose { it?.delete() }
        single<TokenVerifier> { FirebaseTokenVerifier(FirebaseAuth.getInstance(get())) }
        single<IdentityProvider> { FirebaseIdentityProvider(FirebaseAuth.getInstance(get())) }
    }
}
