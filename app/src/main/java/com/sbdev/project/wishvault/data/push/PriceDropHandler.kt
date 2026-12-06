package com.sbdev.project.wishvault.data.push

import androidx.room.withTransaction
import com.sbdev.project.wishvault.data.local.PriceHistoryEntity
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** What a price-drop notification shows. */
data class PriceDropAlert(
    val itemId: Long,
    val name: String,
    val imageUrl: String?,
    val oldPrice: Double,
    val newPrice: Double,
    val currency: String,
)

fun interface PriceDropNotifier {
    suspend fun show(alert: PriceDropAlert)
}

/** What a back-in-stock notification shows; [price] null: the page showed none. */
data class BackInStockAlert(
    val itemId: Long,
    val name: String,
    val imageUrl: String?,
    val price: Double?,
    val currency: String,
)

fun interface BackInStockNotifier {
    suspend fun show(alert: BackInStockAlert)
}

enum class PriceDropOutcome {
    /** Saved and shown. */
    NOTIFIED,

    /** Not a price-drop message, or malformed. */
    IGNORED,

    /** For an account that isn't signed in on this phone. */
    OTHER_ACCOUNT,

    /** The item isn't on this phone (deleted, or not synced yet). */
    UNKNOWN_ITEM,

    /** Bought already: no alert. */
    PURCHASED,

    /** This check (or a later one) was already applied, e.g. a repeated push. */
    STALE,

    /** The price isn't lower than what the phone has. */
    NOT_A_DROP,
}

/**
 * Applies a price-drop push to the local item and shows a notification. Works with the app
 * closed (called from the messaging service).
 *
 * The item's sync status and `updated_at` are left alone: the server already has the new
 * price, and the next sync brings the same values. Only the phone's own fields change with it
 * (unread-drop flag, alert shown again, last checked).
 */
@Singleton
class PriceDropHandler @Inject constructor(
    private val db: WishlistDatabase,
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
    private val notifier: PriceDropNotifier,
) {
    suspend fun handle(data: Map<String, String>): PriceDropOutcome {
        val message = PriceDropMessage.from(data) ?: return PriceDropOutcome.IGNORED
        if (auth.currentUser.value?.uid != message.uid) return PriceDropOutcome.OTHER_ACCOUNT

        var alert: PriceDropAlert? = null
        val outcome = db.withTransaction {
            val item = db.itemDao.getByUuid(message.itemId) ?: return@withTransaction PriceDropOutcome.UNKNOWN_ITEM
            val id = item.id ?: return@withTransaction PriceDropOutcome.UNKNOWN_ITEM
            if (item.isPurchased) return@withTransaction PriceDropOutcome.PURCHASED
            // Stale when a later check is already here, or this push was handled already (same check,
            // drop still unread). A sync can bring this very check (same time) before its push
            // arrives, e.g. after a night offline: that still deserves the alert.
            val lastChecked = item.lastCheckedAt ?: 0
            if (lastChecked > message.checkedAt || (lastChecked == message.checkedAt && item.hasUnreadDrop)) {
                return@withTransaction PriceDropOutcome.STALE
            }

            // The phone may already have the new price from a sync; then the push says what it was.
            val before = if (item.price > message.newPrice) item.price else message.oldPrice ?: item.price
            if (before <= message.newPrice) return@withTransaction PriceDropOutcome.NOT_A_DROP

            db.itemDao.applyPushedDrop(id, message.newPrice, before, message.checkedAt)
            if (item.price != message.newPrice) {
                db.priceHistoryDao.insert(PriceHistoryEntity(itemId = id, price = message.newPrice, recordedAt = message.checkedAt))
            }
            alert = PriceDropAlert(
                itemId = id,
                name = item.name,
                imageUrl = item.imageUrl,
                oldPrice = before,
                newPrice = message.newPrice,
                currency = message.currency ?: item.currency ?: settings.settings.first().currencyCode,
            )
            PriceDropOutcome.NOTIFIED
        }
        alert?.let { notifier.show(it) }
        return outcome
    }
}
