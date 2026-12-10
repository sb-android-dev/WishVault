package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.config.AppConfig
import com.sbdev.project.wishvault.api.config.DatabaseConfig
import com.sbdev.project.wishvault.api.routes.CONTACT_EMAIL_PLACEHOLDER
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegalPagesTest {

    private fun ApplicationTestBuilder.setUp(contactEmail: String?) {
        application {
            module(
                fakeModule(),
                module {
                    single {
                        AppConfig(port = 0, database = DatabaseConfig("jdbc:postgresql://unused/db", null, null), contactEmail = contactEmail)
                    }
                },
            )
        }
    }

    @Test
    fun `the privacy policy is public html with the contact address`() = testApplication {
        setUp(contactEmail = "privacy@example.com")
        val response = client.get("/privacy")
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.contentType()!!.match(ContentType.Text.Html))
        val body = response.bodyAsText()
        assertTrue("WishVault privacy policy" in body)
        assertTrue("mailto:privacy@example.com" in body)
        assertFalse(CONTACT_EMAIL_PLACEHOLDER in body)
        assertTrue("public" in response.headers[HttpHeaders.CacheControl].orEmpty())
    }

    @Test
    fun `the account deletion page is public and links the policy`() = testApplication {
        setUp(contactEmail = "privacy@example.com")
        val response = client.get("/delete-account")
        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue("Delete your WishVault account" in body)
        assertTrue("mailto:privacy@example.com?subject=" in body)
        assertTrue("href=\"/privacy\"" in body)
    }

    @Test
    fun `without a contact address the placeholder stays`() = testApplication {
        setUp(contactEmail = null)
        assertTrue(CONTACT_EMAIL_PLACEHOLDER in client.get("/privacy").bodyAsText())
    }

    @Test
    fun `the contact address is escaped`() = testApplication {
        setUp(contactEmail = "a<b>@example.com")
        val body = client.get("/privacy").bodyAsText()
        assertTrue("a&lt;b&gt;@example.com" in body)
        assertFalse("a<b>@example.com" in body)
    }
}
