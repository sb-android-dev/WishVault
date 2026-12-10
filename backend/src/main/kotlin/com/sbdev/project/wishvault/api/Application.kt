package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.CronConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.jobs.SweepLauncher
import com.sbdev.project.wishvault.api.plugins.FIREBASE_AUTH
import com.sbdev.project.wishvault.api.plugins.configureAuthentication
import com.sbdev.project.wishvault.api.plugins.configureCallLogging
import com.sbdev.project.wishvault.api.plugins.configureProtection
import com.sbdev.project.wishvault.api.plugins.configureSerialization
import com.sbdev.project.wishvault.api.plugins.configureStatusPages
import com.sbdev.project.wishvault.api.plugins.userRateLimited
import com.sbdev.project.wishvault.api.routes.healthRoutes
import com.sbdev.project.wishvault.api.routes.jobRoutes
import com.sbdev.project.wishvault.api.routes.legalRoutes
import com.sbdev.project.wishvault.api.routes.priceRoutes
import com.sbdev.project.wishvault.api.routes.syncRoutes
import com.sbdev.project.wishvault.api.routes.userRoutes
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.authenticate
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import org.koin.core.module.Module
import org.koin.ktor.ext.get
import org.koin.ktor.ext.getKoin
import org.koin.ktor.plugin.Koin
import org.koin.logger.slf4jLogger

fun main() {
    val config = AppConfig.fromEnv()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        module(appModule(config))
    }.start(wait = true)
}

/**
 * Installs plugins and routes. Dependencies come from [dependencies]; later modules override
 * earlier ones, so tests can swap the database or token verification for fakes.
 */
fun Application.module(vararg dependencies: Module) {
    install(Koin) {
        allowOverride(true)
        slf4jLogger()
        modules(*dependencies)
    }
    configureCallLogging()
    configureSerialization()
    configureStatusPages()
    configureProtection(get())
    configureAuthentication(verifier = get(), provisioner = get())

    routing {
        healthRoutes(get(), getKoin().getOrNull<AppConfig>()?.version)
        legalRoutes(getKoin().getOrNull<AppConfig>()?.contactEmail)
        jobRoutes(getKoin().getOrNull<CronConfig>(), getKoin().getOrNull<SweepLauncher>())
        authenticate(FIREBASE_AUTH) {
            userRateLimited {
                route("/api/v1") {
                    userRoutes(get(), get(), get())
                    syncRoutes(get(), get())
                    priceRoutes(get())
                }
            }
        }
    }
}
