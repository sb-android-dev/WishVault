package com.sbdev.project.wishvault.data.push

import androidx.room.withTransaction
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.model.StockStatus
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A back-in-stock push: an item's product was out of stock and a phone (any user's) found it
 * available again. FCM data message, all values strings:
 *
 * | key         | value                                                      |
 * |-------------|------------------------------------------------------------|
 * | `type`      | `back_in_stock`                                            |
 * | `uid`       | account the alert is for (ignored if another is signed in) |
 * | `itemId`    | the item's server ID (uuid)                                |
 * | `checkedAt` | when the product was seen available, epoch millis          |
 */
data class BackInStockMessage(val uid: String, val itemId: String, val checkedAt: Long) {
    companion object {
        const val TYPE = "back_in_stock"

        fun from(data: Map<String, String>): BackInStockMessage? {
            if (data["type"] != TYPE) return null
            val uid = data["uid"]?.takeIf { it.isNotBlank() } ?: return null
            val itemId = data["itemId"]?.takeIf { it.isNotBlank() } ?: return null
            val checkedAt = data["checkedAt"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            return BackInStockMessage(uid, itemId, checkedAt)
        }
    }
}

/**
 * Marks the item available again and notifies. The phone that found it applied this itself
 * (the item is already in stock there), so the push is stale on that phone and only the
 * account's other phones, and other users tracking the product, show it.
 */
@Singleton
class BackInStockHandler @Inject constructor(
    private val db: WishlistDatabase,
    private val auth: AuthRepository,
    private val settings: SettingsRepository,
    private val notifier: BackInStockNotifier,
) {
    suspend fun handle(data: Map<String, String>): PriceDropOutcome {
        val message = BackInStockMessage.from(data) ?: return PriceDropOutcome.IGNORED
        if (auth.currentUser.value?.uid != message.uid) return PriceDropOutcome.OTHER_ACCOUNT

        var alert: BackInStockAlert? = null
        val outcome = db.withTransaction {
            val item = db.itemDao.getByUuid(message.itemId) ?: return@withTransaction PriceDropOutcome.UNKNOWN_ITEM
            val id = item.id ?: return@withTransaction PriceDropOutcome.UNKNOWN_ITEM
            if (item.isPurchased) return@withTransaction PriceDropOutcome.PURCHASED
            if (item.stockStatus == StockStatus.IN_STOCK.name) return@withTransaction PriceDropOutcome.STALE
            // Delivered late: this phone read the page again since, and what it saw stands.
            if ((item.lastCheckedAt ?: 0) > message.checkedAt) return@withTransaction PriceDropOutcome.STALE
            db.itemDao.setStock(id, StockStatus.IN_STOCK.name, goneSince = null)
            alert = BackInStockAlert(
                itemId = id,
                name = item.name,
                imageUrl = item.imageUrl,
                price = item.price.takeIf { it > 0 },
                currency = item.currency ?: settings.settings.first().currencyCode,
            )
            PriceDropOutcome.NOTIFIED
        }
        alert?.let { notifier.show(it) }
        return outcome
    }
}
