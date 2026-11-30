package com.sbdev.project.wishvault.data.push

/**
 * A price-drop push, sent by the backend as an FCM **data** message (so the app handles it even
 * when it isn't running). All values are strings, as FCM data requires:
 *
 * | key         | value                                                   |
 * |-------------|---------------------------------------------------------|
 * | `type`      | `price_drop`                                            |
 * | `uid`       | account the alert is for (ignored if another is signed in) |
 * | `itemId`    | the item's server ID (uuid)                             |
 * | `newPrice`  | new price, e.g. `899.00`                                |
 * | `oldPrice`  | price before the drop (optional)                        |
 * | `currency`  | ISO 4217 code (optional)                                |
 * | `checkedAt` | when the server saw the new price, epoch millis         |
 */
data class PriceDropMessage(
    val uid: String,
    val itemId: String,
    val newPrice: Double,
    val oldPrice: Double?,
    val currency: String?,
    val checkedAt: Long,
) {
    companion object {
        const val TYPE = "price_drop"

        /** The message in [data], or null if it isn't a well-formed price drop. */
        fun from(data: Map<String, String>): PriceDropMessage? {
            if (data["type"] != TYPE) return null
            val uid = data["uid"]?.takeIf { it.isNotBlank() } ?: return null
            val itemId = data["itemId"]?.takeIf { it.isNotBlank() } ?: return null
            val newPrice = data["newPrice"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null
            val oldPrice = data["oldPrice"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
            val checkedAt = data["checkedAt"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            return PriceDropMessage(
                uid = uid,
                itemId = itemId,
                newPrice = newPrice,
                oldPrice = oldPrice,
                currency = data["currency"]?.trim()?.takeIf { it.isNotEmpty() },
                checkedAt = checkedAt,
            )
        }
    }
}
