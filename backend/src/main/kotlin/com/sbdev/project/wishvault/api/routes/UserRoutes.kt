package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.auth.AccountDeletion
import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.NotFoundException
import com.sbdev.project.wishvault.api.plugins.user
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.repository.UserRepository
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable

@Serializable
data class MeResponse(
    val uid: String,
    val email: String? = null,
    val displayName: String? = null,
    /** ISO-8601 instant. */
    val createdAt: String,
    /** The app shows its Developer tools to this account. */
    val developer: Boolean = false,
)

@Serializable
data class DeviceTokenBody(
    val token: String,
    val deviceModel: String? = null,
)

@Serializable
data class DeviceTokenRemoval(
    val token: String,
)

/**
 * The caller's account and devices. Must be mounted behind Firebase authentication.
 *
 * - `GET /me`: profile.
 * - `DELETE /me`: delete the account and all of its data.
 * - `POST /devices/token`: register this device's FCM token (after sign-in and on token refresh).
 * - `DELETE /devices/token`: unregister it (on sign-out); the token is in the body, not the URL,
 *   so it stays out of access logs.
 */
fun Route.userRoutes(users: UserRepository, devices: DeviceRepository, accounts: AccountDeletion) {
    route("/me") {
        get {
            val profile = users.find(call.user.uid) ?: throw NotFoundException("No account for this user")
            call.respond(
                MeResponse(
                    uid = profile.uid,
                    email = profile.email,
                    displayName = profile.displayName,
                    createdAt = profile.createdAt.toInstant().toString(),
                    developer = profile.developer,
                )
            )
        }
        delete {
            accounts.delete(call.user.uid)
            call.respond(HttpStatusCode.NoContent)
        }
    }
    route("/devices/token") {
        post {
            val body = call.receive<DeviceTokenBody>()
            devices.register(call.user.uid, validToken(body.token), validModel(body.deviceModel))
            call.respond(HttpStatusCode.NoContent)
        }
        delete {
            val body = call.receive<DeviceTokenRemoval>()
            devices.unregister(call.user.uid, validToken(body.token))
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun validToken(token: String): String = token.trim().takeIf { it.isNotEmpty() && it.length <= 4_096 }
    ?: throw ApiException(HttpStatusCode.UnprocessableEntity, "token must be 1 to 4096 characters")

private fun validModel(model: String?): String? = model?.trim()?.take(100)?.ifEmpty { null }
