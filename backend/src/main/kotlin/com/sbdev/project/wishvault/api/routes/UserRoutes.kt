package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.model.NotFoundException
import com.sbdev.project.wishvault.api.plugins.user
import com.sbdev.project.wishvault.api.repository.UserRepository
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class MeResponse(
    val uid: String,
    val email: String?,
    val displayName: String?,
    /** ISO-8601 instant. */
    val createdAt: String,
)

/** `GET /me`: the signed-in user's profile. Must be mounted behind Firebase authentication. */
fun Route.userRoutes(users: UserRepository) {
    get("/me") {
        val profile = users.find(call.user.uid) ?: throw NotFoundException("No account for this user")
        call.respond(
            MeResponse(
                uid = profile.uid,
                email = profile.email,
                displayName = profile.displayName,
                createdAt = profile.createdAt.toInstant().toString(),
            )
        )
    }
}
