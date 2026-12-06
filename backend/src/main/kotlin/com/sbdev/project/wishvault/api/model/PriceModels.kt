package com.sbdev.project.wishvault.api.model

import kotlinx.serialization.Serializable

/** A price the phone read on an item's product page; [price] null: the page showed none. */
@Serializable
data class PriceObservationDto(
    val itemId: String,
    val price: Double? = null,
    /** ISO 4217 code the page showed, if any. */
    val currency: String? = null,
    /** When the phone read the page, epoch millis. */
    val checkedAt: Long,
    /** `CHECK` (a price check) or `PREVIEW` (the link preview's price, kept when adding). */
    val source: String = "CHECK",
    /** `FOUND`, `NO_PRICE`, `OUT_OF_STOCK` or `GONE`; older apps leave it out (then: by the price). */
    val status: String? = null,
)

@Serializable
data class PriceObservationsBody(val observations: List<PriceObservationDto>)

@Serializable
data class PriceObservationsResult(
    /** Observations applied; the rest (unknown items, over the daily cap, too old) were dropped. */
    val accepted: Int,
)

/** The caller's items whose product no phone has read lately: check these. */
@Serializable
data class DueItemsResponse(val itemIds: List<String>)

/** The "Check prices" button: [granted] once per 12 hours per account. */
@Serializable
data class ManualCheckResponse(
    val granted: Boolean,
    /** When the button can be used again, epoch millis. */
    val nextAllowedAt: Long,
)

/** A price check a phone finished: `AUTO` (daily) or `MANUAL` ("Check prices"). */
@Serializable
data class PriceCheckRunBody(
    val kind: String,
    /** When the check finished, epoch millis. */
    val finishedAt: Long,
)

/** What the app shows under "Check prices", for the whole account. */
@Serializable
data class PriceCheckStatusResponse(
    /** The account's last price check from any phone, epoch millis; null: none yet. */
    val lastCheckAt: Long? = null,
    /** `AUTO` or `MANUAL`. */
    val lastCheckKind: String? = null,
    /** When "Check prices" can next be used, epoch millis; null: now. */
    val nextManualCheckAt: Long? = null,
)
