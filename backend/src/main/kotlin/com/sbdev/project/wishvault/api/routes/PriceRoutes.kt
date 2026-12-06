package com.sbdev.project.wishvault.api.routes

import com.sbdev.project.wishvault.api.prices.ObservationStatus
import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.DueItemsResponse
import com.sbdev.project.wishvault.api.model.ManualCheckResponse
import com.sbdev.project.wishvault.api.model.PriceCheckRunBody
import com.sbdev.project.wishvault.api.model.PriceCheckStatusResponse
import com.sbdev.project.wishvault.api.model.PriceObservationDto
import com.sbdev.project.wishvault.api.model.PriceObservationsBody
import com.sbdev.project.wishvault.api.model.PriceObservationsResult
import com.sbdev.project.wishvault.api.plugins.user
import com.sbdev.project.wishvault.api.prices.CheckKind
import com.sbdev.project.wishvault.api.prices.ObservationSource
import com.sbdev.project.wishvault.api.prices.PriceObservation
import com.sbdev.project.wishvault.api.prices.PriceObservationService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.time.Instant
import java.time.ZoneOffset
import kotlin.uuid.Uuid

/**
 * Phone price checks, scoped to the signed-in caller. Mount behind Firebase authentication.
 *
 * - `POST /prices/observations`: prices the phone read; shared with everyone tracking the product.
 * - `GET /prices/due`: the caller's items no phone has read the product of lately.
 * - `POST /prices/manual-check`: takes the account's "Check prices" slot (once per 12 hours).
 * - `POST /prices/checks`: a price check the phone finished (AUTO or MANUAL).
 * - `GET /prices/status`: the account's last price check and next "Check prices" slot.
 */
fun Route.priceRoutes(service: PriceObservationService) {
    route("/prices") {
        post("/observations") {
            val body = call.receive<PriceObservationsBody>()
            if (body.observations.size > MAX_OBSERVATIONS) badRequest("At most $MAX_OBSERVATIONS observations per request")
            val accepted = service.report(call.user.uid, body.observations.map { it.validated() })
            call.respond(PriceObservationsResult(accepted))
        }
        get("/due") {
            call.respond(DueItemsResponse(service.dueItems(call.user.uid).map { it.toString() }))
        }
        post("/checks") {
            val body = call.receive<PriceCheckRunBody>()
            val kind = CheckKind.entries.firstOrNull { it.name == body.kind } ?: badRequest("kind must be AUTO or MANUAL")
            if (body.finishedAt <= 0) badRequest("finishedAt must be epoch millis")
            service.recordCheck(call.user.uid, kind, Instant.ofEpochMilli(body.finishedAt).atOffset(ZoneOffset.UTC))
            call.respond(HttpStatusCode.NoContent)
        }
        get("/status") {
            val status = service.checkStatus(call.user.uid)
            call.respond(
                PriceCheckStatusResponse(
                    lastCheckAt = status.lastCheckAt?.toInstant()?.toEpochMilli(),
                    lastCheckKind = status.lastCheckKind?.name,
                    nextManualCheckAt = status.nextManualCheckAt?.toInstant()?.toEpochMilli(),
                )
            )
        }
        post("/manual-check") {
            val slot = service.takeManualCheck(call.user.uid)
            call.respond(ManualCheckResponse(slot.granted, slot.nextAllowedAt.toInstant().toEpochMilli()))
        }
    }
}

private fun PriceObservationDto.validated(): PriceObservation {
    val id = Uuid.parseOrNull(itemId) ?: badRequest("itemId must be a UUID")
    if (price != null && !(price.isFinite() && price > 0 && price < MAX_PRICE)) badRequest("price must be positive and below $MAX_PRICE")
    val code = currency?.trim()?.takeIf { it.isNotEmpty() }
    if (code != null && code.length > 10) badRequest("currency must be at most 10 characters")
    val from = ObservationSource.entries.firstOrNull { it.name == source } ?: badRequest("source must be CHECK or PREVIEW")
    if (checkedAt <= 0) badRequest("checkedAt must be epoch millis")
    val shown = when (status) {
        null -> if (price == null) ObservationStatus.NO_PRICE else ObservationStatus.FOUND
        else -> ObservationStatus.entries.firstOrNull { it.name == status } ?: badRequest("status must be FOUND, NO_PRICE, OUT_OF_STOCK or GONE")
    }
    if (shown == ObservationStatus.FOUND && price == null) badRequest("a FOUND observation needs a price")
    // Only a FOUND page's price counts; others' are stale or misread.
    val kept = if (shown == ObservationStatus.FOUND) price else null
    return PriceObservation(id, kept, code.takeIf { kept != null }, Instant.ofEpochMilli(checkedAt).atOffset(ZoneOffset.UTC), from, shown)
}

private fun badRequest(message: String): Nothing = throw ApiException(HttpStatusCode.BadRequest, message)

private const val MAX_OBSERVATIONS = 50
private const val MAX_PRICE = 10_000_000_000.0
