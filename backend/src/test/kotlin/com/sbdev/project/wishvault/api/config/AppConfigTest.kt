package com.sbdev.project.wishvault.api.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AppConfigTest {

    @Test
    fun `converts a Neon connection string to JDBC`() {
        val config = DatabaseConfig.fromUrl(
            "postgresql://wish_owner:p%40ss@ep-cool-river-123-pooler.ap-southeast-1.aws.neon.tech/wishvault" +
                "?sslmode=require&channel_binding=require",
        )
        assertEquals(
            "jdbc:postgresql://ep-cool-river-123-pooler.ap-southeast-1.aws.neon.tech/wishvault" +
                "?sslmode=require&channelBinding=require",
            config.jdbcUrl,
        )
        assertEquals("wish_owner", config.user)
        assertEquals("p@ss", config.password)
    }

    @Test
    fun `keeps an explicit port and accepts the postgres scheme`() {
        val config = DatabaseConfig.fromUrl("postgres://u:p@localhost:5433/db")
        assertEquals("jdbc:postgresql://localhost:5433/db", config.jdbcUrl)
    }

    @Test
    fun `passes JDBC URLs through and prefers separate credentials`() {
        val config = DatabaseConfig.fromUrl("jdbc:postgresql://localhost/db", user = "admin", password = "secret")
        assertEquals("jdbc:postgresql://localhost/db", config.jdbcUrl)
        assertEquals("admin", config.user)
        assertEquals("secret", config.password)
    }

    @Test
    fun `URL without credentials leaves them unset`() {
        val config = DatabaseConfig.fromUrl("postgresql://localhost/db")
        assertNull(config.user)
        assertNull(config.password)
    }

    @Test
    fun `never prints the password`() {
        val config = DatabaseConfig.fromUrl("postgresql://u:hunter2@localhost/db")
        assert("hunter2" !in config.toString())
    }

    @Test
    fun `reads settings from the environment with defaults`() {
        val key = "FIREBASE_SERVICE_ACCOUNT_JSON" to "{}"
        val config = AppConfig.fromEnv(mapOf("DATABASE_URL" to "postgresql://u:p@localhost/db", key))
        assertEquals(AppConfig.DEFAULT_PORT, config.port)
        assertEquals(DatabaseConfig.DEFAULT_POOL_SIZE, config.database.maxPoolSize)
        assertEquals("{}", config.firebase?.serviceAccountJson)
        assertEquals(null, config.contactEmail)

        val custom = AppConfig.fromEnv(
            mapOf(
                "DATABASE_URL" to "postgresql://localhost/db", "PORT" to "9000", "DATABASE_POOL_SIZE" to "3",
                "CONTACT_EMAIL" to "privacy@example.com", key,
            ),
        )
        assertEquals(9000, custom.port)
        assertEquals("privacy@example.com", custom.contactEmail)
        assertEquals(3, custom.database.maxPoolSize)
    }

    @Test
    fun `fails fast without a database URL`() {
        assertFailsWith<IllegalStateException> { AppConfig.fromEnv(mapOf("FIREBASE_SERVICE_ACCOUNT_JSON" to "{}")) }
    }

    @Test
    fun `fails fast without a Firebase key`() {
        assertFailsWith<IllegalStateException> { AppConfig.fromEnv(mapOf("DATABASE_URL" to "postgresql://localhost/db")) }
    }
}
