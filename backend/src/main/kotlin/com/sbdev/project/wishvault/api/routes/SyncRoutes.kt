package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.CategoryBody
import com.sbdev.project.wishvault.api.model.ItemBody
import com.sbdev.project.wishvault.api.model.NotFoundException
import com.sbdev.project.wishvault.api.model.WishlistBody
import com.sbdev.project.wishvault.api.plugins.user
import com.sbdev.project.wishvault.api.repository.SyncRepository
import com.sbdev.project.wishvault.api.repository.SyncValidator
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import kotlin.uuid.Uuid

/**
 * The sync API, always scoped to the signed-in caller. Mount behind Firebase authentication.
 *
 * - `PUT /lists|categories|items/{id}`: create or update (last write wins on `updatedAt`).
 * - `DELETE /lists|categories|items/{id}?deletedAt={millis}`: soft delete; idempotent.
 * - `GET /changes?since={cursor}&limit={n}`: everything changed after the cursor.
 * - `GET /items/{id}/history?limit={n}`: price points, oldest first.
 */
fun Route.syncRoutes(repository: SyncRepository, validator: SyncValidator) {
    route("/lists/{id}") {
        put {
            val body = call.receive<WishlistBody>()
            call.respond(repository.upsertList(call.user.uid, call.pathId(), validator.list(body)))
        }
        delete {
            repository.deleteList(call.user.uid, call.pathId(), validator.deletedAt(call.longParam("deletedAt")))
            call.respond(HttpStatusCode.NoContent)
        }
    }
    route("/categories/{id}") {
        put {
            val body = call.receive<CategoryBody>()
            call.respond(repository.upsertCategory(call.user.uid, call.pathId(), validator.category(body)))
        }
        delete {
            repository.deleteCategory(call.user.uid, call.pathId(), validator.deletedAt(call.longParam("deletedAt")))
            call.respond(HttpStatusCode.NoContent)
        }
    }
    route("/items/{id}") {
        put {
            val body = call.receive<ItemBody>()
            call.respond(repository.upsertItem(call.user.uid, call.pathId(), validator.item(body)))
        }
        delete {
            repository.deleteItem(call.user.uid, call.pathId(), validator.deletedAt(call.longParam("deletedAt")))
            call.respond(HttpStatusCode.NoContent)
        }
        get("/history") {
            val limit = call.longParam("limit")?.toInt() ?: DEFAULT_HISTORY_LIMIT
            if (limit !in 1..MAX_HISTORY_LIMIT) badRequest("limit must be between 1 and $MAX_HISTORY_LIMIT")
            val points = repository.history(call.user.uid, call.pathId(), limit)
                ?: throw NotFoundException("No such item")
            call.respond(points)
        }
    }
    get("/changes") {
        val since = call.longParam("since") ?: 0
        if (since < 0) badRequest("since must not be negative")
        val limit = call.longParam("limit")?.toInt() ?: DEFAULT_CHANGES_LIMIT
        if (limit !in 1..MAX_CHANGES_LIMIT) badRequest("limit must be between 1 and $MAX_CHANGES_LIMIT")
        call.respond(repository.changes(call.user.uid, since, limit))
    }
}

private const val DEFAULT_CHANGES_LIMIT = 500
private const val MAX_CHANGES_LIMIT = 1_000
private const val DEFAULT_HISTORY_LIMIT = 1_000
private const val MAX_HISTORY_LIMIT = 5_000

private fun ApplicationCall.pathId(): Uuid =
    parameters["id"]?.let { runCatching { Uuid.parse(it) }.getOrNull() } ?: badRequest("The ID in the path is not a valid UUID")

private fun ApplicationCall.longParam(name: String): Long? =
    request.queryParameters[name]?.let { it.toLongOrNull() ?: badRequest("$name must be a whole number") }

private fun badRequest(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest, message)
