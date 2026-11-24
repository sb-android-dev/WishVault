package com.sbdev.project.wishvault.api.config

import com.google.auth.oauth2.ServiceAccountCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.slf4j.LoggerFactory

object FirebaseAdmin {
    private const val APP_NAME = "wishvault"
    private val log = LoggerFactory.getLogger(FirebaseAdmin::class.java)

    /**
     * Starts the Firebase Admin SDK from the service-account key. Fails fast on a malformed key or
     * one from a different project than [FirebaseConfig.expectedProjectId], since every sign-in
     * would be rejected otherwise.
     */
    fun initialize(config: FirebaseConfig): FirebaseApp {
        val credentials = try {
            ServiceAccountCredentials.fromStream(config.serviceAccountJson.byteInputStream())
        } catch (e: Exception) {
            throw IllegalStateException("The Firebase service-account key is not valid JSON for a service account", e)
        }
        val projectId = credentials.projectId ?: error("The Firebase service-account key has no project_id")
        config.expectedProjectId?.let { expected ->
            check(projectId == expected) {
                "The Firebase service-account key is for project '$projectId', expected '$expected'"
            }
        }
        val options = FirebaseOptions.builder()
            .setCredentials(credentials)
            .setProjectId(projectId)
            .build()
        // A named app, so a second Koin start (as in tests) gets its own instance.
        FirebaseApp.getApps().firstOrNull { it.name == APP_NAME }?.delete()
        return FirebaseApp.initializeApp(options, APP_NAME).also {
            log.info("Firebase Admin initialised for project {}", projectId)
        }
    }
}
