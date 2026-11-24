package com.sbdev.project.wishvault.api.config

import com.google.firebase.auth.FirebaseAuth
import com.sbdev.project.wishvault.api.auth.FirebaseTokenVerifier
import com.sbdev.project.wishvault.api.auth.InvalidTokenException
import com.sbdev.project.wishvault.api.fakeServiceAccountJson
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FirebaseConfigTest {

    private val json = fakeServiceAccountJson("my-project")

    @Test
    fun `reads the key from FIREBASE_SERVICE_ACCOUNT_JSON`() {
        val config = FirebaseConfig.fromEnv(mapOf("FIREBASE_SERVICE_ACCOUNT_JSON" to json, "FIREBASE_PROJECT_ID" to "my-project"))
        assertEquals(json, config.serviceAccountJson)
        assertEquals("my-project", config.expectedProjectId)
    }

    @Test
    fun `reads the key from a GOOGLE_APPLICATION_CREDENTIALS file`() {
        val file = File.createTempFile("service-account", ".json").apply { writeText(json); deleteOnExit() }
        val config = FirebaseConfig.fromEnv(mapOf("GOOGLE_APPLICATION_CREDENTIALS" to file.path))
        assertEquals(json, config.serviceAccountJson)
    }

    @Test
    fun `missing key fails fast`() {
        assertFailsWith<IllegalStateException> { FirebaseConfig.fromEnv(emptyMap()) }
        assertFailsWith<IllegalStateException> {
            FirebaseConfig.fromEnv(mapOf("GOOGLE_APPLICATION_CREDENTIALS" to "does-not-exist.json"))
        }
    }

    @Test
    fun `toString never includes the key`() {
        assertTrue("PRIVATE KEY" !in FirebaseConfig(json).toString())
    }

    @Test
    fun `initialises for the expected project`() {
        val app = FirebaseAdmin.initialize(FirebaseConfig(json, expectedProjectId = "my-project"))
        try {
            assertEquals("my-project", app.options.projectId)
        } finally {
            app.delete()
        }
    }

    @Test
    fun `rejects a key from another project`() {
        val error = assertFailsWith<IllegalStateException> {
            FirebaseAdmin.initialize(FirebaseConfig(json, expectedProjectId = "someone-else"))
        }
        assertTrue("my-project" in error.message!!)
    }

    @Test
    fun `rejects a malformed key`() {
        assertFailsWith<IllegalStateException> { FirebaseAdmin.initialize(FirebaseConfig("""{"type":"nope"}""")) }
    }

    @Test
    fun `real verifier rejects a malformed token as invalid`() = runBlocking {
        val app = FirebaseAdmin.initialize(FirebaseConfig(json))
        try {
            val verifier = FirebaseTokenVerifier(FirebaseAuth.getInstance(app))
            assertFailsWith<InvalidTokenException> { verifier.verify("not-a-jwt") }
            Unit
        } finally {
            app.delete()
        }
    }
}
