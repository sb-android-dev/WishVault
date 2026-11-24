package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.appModule
import com.sbdev.project.wishvault.api.plugins.configureCallLogging
import com.sbdev.project.wishvault.api.plugins.configureSerialization
import com.sbdev.project.wishvault.api.plugins.configureStatusPages
import com.sbdev.project.wishvault.api.routes.ReadinessCheck
import com.sbdev.project.wishvault.api.routes.healthRoutes
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import org.koin.core.module.Module
import org.koin.ktor.ext.inject
import org.koin.ktor.plugin.Koin
import org.koin.logger.slf4jLogger

fun main() {
    val config = AppConfig.fromEnv()
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        module(appModule(config))
    }.start(wait = true)
}

/**
 * Installs plugins and routes. Dependencies come from [dependencies], so tests can swap the
 * database for an embedded one or a fake.
 */
fun Application.module(dependencies: Module) {
    install(Koin) {
        slf4jLogger()
        modules(dependencies)
    }
    configureCallLogging()
    configureSerialization()
    configureStatusPages()

    val readiness by inject<ReadinessCheck>()
    routing {
        healthRoutes(readiness)
    }
}
