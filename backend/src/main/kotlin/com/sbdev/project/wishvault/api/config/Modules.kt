package com.sbdev.project.wishvault.api.config

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.sbdev.project.wishvault.api.auth.AccountDeletion
import com.sbdev.project.wishvault.api.auth.FirebaseIdentityProvider
import com.sbdev.project.wishvault.api.auth.FirebaseTokenVerifier
import com.sbdev.project.wishvault.api.auth.IdentityProvider
import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.auth.UserProvisioner
import com.sbdev.project.wishvault.api.jobs.DatabasePriceSweep
import com.sbdev.project.wishvault.api.jobs.HttpProductPriceFetcher
import com.sbdev.project.wishvault.api.jobs.JobRunRepository
import com.sbdev.project.wishvault.api.jobs.DisabledPushSender
import com.sbdev.project.wishvault.api.jobs.FcmPushSender
import com.sbdev.project.wishvault.api.jobs.PriceDropNotifier
import com.sbdev.project.wishvault.api.jobs.PriceRecorder
import com.sbdev.project.wishvault.api.jobs.PushSender
import com.sbdev.project.wishvault.api.jobs.RecordingSweepResults
import com.sbdev.project.wishvault.api.jobs.PriceSweep
import com.sbdev.project.wishvault.api.jobs.ProductPriceFetcher
import com.sbdev.project.wishvault.api.jobs.StoreBackoff
import com.sbdev.project.wishvault.api.jobs.SweepLauncher
import com.sbdev.project.wishvault.api.jobs.SweepRepository
import com.sbdev.project.wishvault.api.jobs.SweepResults
import com.sbdev.project.wishvault.api.plugins.ProtectionConfig
import com.sbdev.project.wishvault.api.prices.PriceCheckLimits
import com.sbdev.project.wishvault.api.prices.PriceObservationRepository
import com.sbdev.project.wishvault.api.prices.PriceObservationService
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.repository.ExposedUserRepository
import com.sbdev.project.wishvault.api.repository.SyncRepository
import com.sbdev.project.wishvault.api.repository.SyncValidator
import com.sbdev.project.wishvault.api.repository.UserRepository
import com.sbdev.project.wishvault.api.routes.DatabaseReadinessCheck
import com.sbdev.project.wishvault.api.routes.ReadinessCheck
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.dsl.onClose
import javax.sql.DataSource

/** Scope of background jobs (price sweeps); cancelled when the server stops. */
val JOBS_SCOPE = named("jobs")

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

    // Prices: phones read them, the server shares them and pushes drops.
    single { PriceRecorder(get()) }
    single<PushSender> {
        getOrNull<FirebaseApp>()?.let { FcmPushSender(FirebaseMessaging.getInstance(it)) } ?: DisabledPushSender()
    }
    single { PriceDropNotifier(get(), get()) }
    single { PriceObservationRepository(get()) }
    single { PriceObservationService(get(), get(), get(), PriceCheckLimits(recheckAfter = config.sweep.recheckAfter)) }

    config.cron?.let { cron ->
        single { cron }
        single<CoroutineScope>(JOBS_SCOPE) { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
            .onClose { it?.cancel() }
        single { JobRunRepository(get(), config.sweep.abandonedAfter) }
        single { SweepRepository(get()) }
        single<ProductPriceFetcher> { HttpProductPriceFetcher() }
        single<SweepResults> { RecordingSweepResults(get(), get()) }
        single { StoreBackoff(config.sweep.storeBackoff, config.sweep.maxStoreBackoff) }
        single<PriceSweep> { DatabasePriceSweep(get(), get(), get(), get(), config.sweep, get()) }
        single { SweepLauncher(get(), get(JOBS_SCOPE)) }
    }

    config.firebase?.let { firebase ->
        single<FirebaseApp>(createdAtStart = true) { FirebaseAdmin.initialize(firebase) }
            .onClose { it?.delete() }
        single<TokenVerifier> { FirebaseTokenVerifier(FirebaseAuth.getInstance(get())) }
        single<IdentityProvider> { FirebaseIdentityProvider(FirebaseAuth.getInstance(get())) }
    }
}
