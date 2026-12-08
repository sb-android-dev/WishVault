package com.sbdev.project.wishvault.api.repository

import com.sbdev.project.wishvault.api.db.ItemStatus
import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.CategoryBody
import com.sbdev.project.wishvault.api.model.ItemBody
import com.sbdev.project.wishvault.api.model.WishlistBody
import io.ktor.http.HttpStatusCode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.uuid.Uuid

/*
 * Request bodies after validation, in database types. Validation failures are 422 problems.
 */

data class ValidList(
    val name: String,
    val emoji: String,
    val sortIndex: Int,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
    val deletedAt: OffsetDateTime?,
)

data class ValidCategory(
    val name: String,
    val color: Int,
    val background: Int,
    val icon: String,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
    val deletedAt: OffsetDateTime?,
)

data class ValidItem(
    val listId: Uuid,
    val categoryId: Uuid?,
    val name: String,
    val note: String,
    val url: String?,
    val normalizedUrl: String?,
    val productHash: String?,
    val imageUrl: String?,
    val priority: Short,
    val currentPrice: BigDecimal?,
    val initialPrice: BigDecimal?,
    val previousPrice: BigDecimal?,
    val targetPrice: BigDecimal?,
    val currency: String?,
    val status: ItemStatus,
    val isPurchased: Boolean,
    val purchasedAt: OffsetDateTime?,
    val targetDate: OffsetDateTime?,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
    /** Edit time of the price fields. */
    val priceUpdatedAt: OffsetDateTime,
    val deletedAt: OffsetDateTime?,
)

class ValidationException(message: String) : ApiException(HttpStatusCode.UnprocessableEntity, message)

/**
 * Validates sync request bodies. Edit timestamps (`updatedAt`, `deletedAt`) more than
 * [maxClockSkew] in the future are clamped to the server's clock: a device whose clock runs fast
 * would otherwise win every conflict until real time caught up.
 */
class SyncValidator(
    private val now: () -> Instant = Instant::now,
    private val maxClockSkew: Duration = Duration.ofMinutes(1),
) {
    fun list(body: WishlistBody): ValidList = ValidList(
        name = text(body.name, "name", max = 100, required = true),
        emoji = text(body.emoji, "emoji", max = 16),
        sortIndex = body.sortIndex,
        createdAt = time(body.createdAt, "createdAt"),
        updatedAt = editTime(body.updatedAt, "updatedAt"),
        deletedAt = body.deletedAt?.let { editTime(it, "deletedAt") },
    )

    fun category(body: CategoryBody): ValidCategory = ValidCategory(
        name = text(body.name, "name", max = 100, required = true),
        color = body.color,
        background = body.background,
        icon = text(body.icon, "icon", max = 64, required = true),
        createdAt = time(body.createdAt, "createdAt"),
        updatedAt = editTime(body.updatedAt, "updatedAt"),
        deletedAt = body.deletedAt?.let { editTime(it, "deletedAt") },
    )

    fun item(body: ItemBody): ValidItem = ValidItem(
        listId = uuid(body.listId, "listId"),
        categoryId = body.categoryId?.let { uuid(it, "categoryId") },
        name = text(body.name, "name", max = 500, required = true),
        note = text(body.note, "note", max = 5_000),
        url = body.url?.let { text(it, "url", max = 4_000) }?.ifBlank { null },
        normalizedUrl = body.normalizedUrl?.let { text(it, "normalizedUrl", max = 4_000) }?.ifBlank { null },
        productHash = body.productHash?.let { text(it, "productHash", max = 64) }?.ifBlank { null },
        imageUrl = body.imageUrl?.let { text(it, "imageUrl", max = 4_000) }?.ifBlank { null },
        priority = body.priority.takeIf { it in 0..10 }?.toShort() ?: invalid("priority must be between 0 and 10"),
        currentPrice = price(body.currentPrice, "currentPrice"),
        initialPrice = price(body.initialPrice, "initialPrice"),
        previousPrice = price(body.previousPrice, "previousPrice"),
        targetPrice = price(body.targetPrice, "targetPrice"),
        currency = body.currency?.let { text(it, "currency", max = 10) }?.ifBlank { null },
        status = ItemStatus.entries.firstOrNull { it.name == body.status }
            ?: invalid("status must be one of ${ItemStatus.entries.joinToString()}"),
        isPurchased = body.isPurchased,
        purchasedAt = body.purchasedAt?.let { time(it, "purchasedAt") },
        targetDate = body.targetDate?.let { time(it, "targetDate") },
        createdAt = time(body.createdAt, "createdAt"),
        updatedAt = editTime(body.updatedAt, "updatedAt"),
        priceUpdatedAt = editTime(body.priceUpdatedAt ?: body.updatedAt, "priceUpdatedAt"),
        deletedAt = body.deletedAt?.let { editTime(it, "deletedAt") },
    )

    /** For `DELETE ?deletedAt=`; defaults to now. */
    fun deletedAt(millis: Long?): OffsetDateTime = millis?.let { editTime(it, "deletedAt") } ?: now().atOffset(ZoneOffset.UTC)

    private fun text(value: String, field: String, max: Int, required: Boolean = false): String {
        val trimmed = value.trim()
        if (required && trimmed.isEmpty()) invalid("$field must not be blank")
        if (trimmed.length > max) invalid("$field is longer than $max characters")
        return trimmed
    }

    private fun price(value: Double?, field: String): BigDecimal? {
        if (value == null) return null
        if (!value.isFinite() || value < 0 || value >= MAX_PRICE) invalid("$field must be between 0 and $MAX_PRICE")
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
    }

    private fun time(millis: Long, field: String): OffsetDateTime {
        if (millis !in MIN_MILLIS..MAX_MILLIS) invalid("$field is not a plausible timestamp")
        return Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC)
    }

    private fun editTime(millis: Long, field: String): OffsetDateTime {
        val parsed = time(millis, field).toInstant()
        val latest = now().plus(maxClockSkew)
        return (if (parsed.isAfter(latest)) now() else parsed).atOffset(ZoneOffset.UTC)
    }

    private companion object {
        const val MAX_PRICE = 10_000_000_000.0 // NUMERIC(12,2)
        const val MIN_MILLIS = 946_684_800_000L // 2000-01-01
        const val MAX_MILLIS = 4_102_444_800_000L // 2100-01-01
    }
}

fun uuid(value: String, field: String): Uuid = runCatching { Uuid.parse(value) }.getOrNull()
    ?: invalid("$field is not a valid UUID")

private fun invalid(message: String): Nothing = throw ValidationException(message)
