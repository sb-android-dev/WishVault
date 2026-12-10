package com.sbdev.project.wishvault.api.routes

import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import org.slf4j.LoggerFactory

/** Placeholder in the pages for the contact address. */
const val CONTACT_EMAIL_PLACEHOLDER = "{{CONTACT_EMAIL}}"

/**
 * Public pages Google Play links to, no sign-in needed:
 * - `GET /privacy`: the privacy policy.
 * - `GET /delete-account`: how to delete an account, also without the app.
 *
 * Both are static HTML from `resources/legal/`, with [contactEmail] (`CONTACT_EMAIL`) filled in.
 */
fun Route.legalRoutes(contactEmail: String?) {
    if (contactEmail == null) {
        LoggerFactory.getLogger("LegalRoutes").warn("CONTACT_EMAIL is not set: the privacy pages show a placeholder")
    }
    val pages = mapOf(
        "/privacy" to "privacy.html",
        "/delete-account" to "delete-account.html",
    ).mapValues { (_, file) -> legalPage(file, contactEmail) }

    for ((path, html) in pages) {
        get(path) {
            call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 3600, visibility = CacheControl.Visibility.Public))
            call.respondText(html, ContentType.Text.Html.withCharset(Charsets.UTF_8))
        }
    }
}

internal fun legalPage(file: String, contactEmail: String?): String {
    val html = checkNotNull(object {}.javaClass.getResource("/legal/$file")) { "Missing resource legal/$file" }
        .readText()
    return if (contactEmail == null) html else html.replace(CONTACT_EMAIL_PLACEHOLDER, escapeHtml(contactEmail))
}

private fun escapeHtml(text: String) = text
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
