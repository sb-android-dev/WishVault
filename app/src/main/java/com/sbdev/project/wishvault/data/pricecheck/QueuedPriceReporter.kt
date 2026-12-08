package com.sbdev.project.wishvault.data.pricecheck

import com.sbdev.project.wishvault.data.local.PendingPriceObservationEntity
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.pricecheck.ObservedStatus
import com.sbdev.project.wishvault.domain.pricecheck.PriceReporter
import com.sbdev.project.wishvault.domain.pricecheck.PriceSource
import com.sbdev.project.wishvault.product.price.PagePrice
import javax.inject.Inject

/**
 * Queues a price reading for the server (uploaded by the next sync, see SyncEngine), so it
 * survives being offline. Signed out there is no one to share with, so nothing is queued.
 */
class QueuedPriceReporter @Inject constructor(
    private val db: WishlistDatabase,
    private val auth: AuthRepository,
) : PriceReporter {

    override suspend fun report(itemId: Long, price: PagePrice?, checkedAt: Long, source: PriceSource, status: ObservedStatus) {
        if (auth.currentUser.value == null) return
        val uuid = db.itemDao.getEntity(itemId)?.uuid ?: return
        db.syncDao.addObservation(
            PendingPriceObservationEntity(
                itemUuid = uuid,
                price = price?.amount,
                currency = price?.currency,
                checkedAt = checkedAt,
                source = source.name,
                status = status.name,
            )
        )
    }
}
