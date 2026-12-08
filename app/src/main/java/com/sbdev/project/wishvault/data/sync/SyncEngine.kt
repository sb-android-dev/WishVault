package com.sbdev.project.wishvault.data.sync

import android.util.Log
import androidx.room.withTransaction
import com.sbdev.project.wishvault.data.local.PriceHistoryEntity
import com.sbdev.project.wishvault.data.local.SyncEntityType
import com.sbdev.project.wishvault.data.local.SyncStateEntity
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.CategoryDto
import com.sbdev.project.wishvault.data.remote.ChangesResponse
import com.sbdev.project.wishvault.data.remote.PriceObservationDto
import com.sbdev.project.wishvault.data.remote.ItemDto
import com.sbdev.project.wishvault.data.remote.SyncRemote
import com.sbdev.project.wishvault.data.remote.WishlistDto
import com.sbdev.project.wishvault.data.repository.Clock
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.model.Wishlist
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncOutcome {
    /** [rejected] rows were refused by the server (e.g. invalid data); they stay pending. */
    data class Synced(val uploaded: Int, val downloaded: Int, val rejected: Int) : SyncOutcome
    data object NotSignedIn : SyncOutcome
    data class Failed(val error: ApiError) : SyncOutcome
}

/** Clears the phone's data back to a fresh install (database, local photos, reminders). */
fun interface LocalDataReset {
    suspend fun reset()
}

/**
 * Two-way sync between Room and the backend.
 *
 * 1. **Push**: pending lists, then categories, then items (the server needs an item's list and
 *    category first), then pending deletions. An uploaded row is marked `SYNCED` only if it
 *    wasn't edited while uploading.
 * 2. **Pull**: `/changes` after the stored cursor, page by page; each page and the new cursor
 *    are applied in one transaction, so an interrupted pull resumes where it stopped.
 *
 * Conflicts are last-write-wins on `updated_at`, matching the server: a local pending change
 * newer than the server's version is kept (and uploaded next time), anything else takes the
 * server's version.
 *
 * Local data belongs to one account (`sync_state.account_uid`). On the first sync after sign-in
 * the phone's rows are merged into the account ([adoptServerIds]); if another account's data is
 * still here (an interrupted sign-out), it is cleared first.
 */
@Singleton
class SyncEngine @Inject constructor(
    private val db: WishlistDatabase,
    private val remote: SyncRemote,
    private val auth: AuthRepository,
    private val clock: Clock,
    private val localData: LocalDataReset,
) {
    private val mutex = Mutex()

    /** uuids of items downloaded for the first time in the current page (they get their history). */
    private val newItems = mutableSetOf<String>()

    /** Clears local data, waiting for a sync in progress to finish first. */
    suspend fun resetLocalData() = mutex.withLock { localData.reset() }

    suspend fun sync(): SyncOutcome = mutex.withLock {
        val uid = auth.currentUser.value?.uid ?: return SyncOutcome.NotSignedIn
        var state = db.syncDao.getState() ?: SyncStateEntity()
        if (state.accountUid != null && state.accountUid != uid) {
            Log.w(TAG, "Local data belongs to another account; clearing it")
            localData.reset()
            state = SyncStateEntity()
        }
        if (state.accountUid == null) {
            adoptServerIds()?.let { return SyncOutcome.Failed(it) }
            state = SyncStateEntity(changeCursor = 0, accountUid = uid)
            db.syncDao.setState(state)
        }
        newItems.clear()

        val push = Counter()
        val failure = pushLists(push) ?: pushCategories(push) ?: pushItems(push) ?: pushDeletions(push)
            ?: pushPriceObservations()
        if (failure != null) return SyncOutcome.Failed(failure)

        var downloaded = 0
        var cursor = state.changeCursor
        while (true) {
            val page = when (val result = remote.changes(cursor, PAGE_SIZE)) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> return SyncOutcome.Failed(result.error)
            }
            db.withTransaction {
                apply(page)
                db.syncDao.setState(SyncStateEntity(changeCursor = page.nextCursor, accountUid = uid))
            }
            downloaded += page.lists.size + page.categories.size + page.items.size
            // Per page, not at the end: a pull that fails on a later page doesn't come back for
            // the items this one brought (the stored cursor is past them).
            downloadHistoryOfNewItems()
            cursor = page.nextCursor
            if (!page.hasMore) break
        }
        SyncOutcome.Synced(push.uploaded, downloaded, push.rejected)
    }

    // --- First sign-in -------------------------------------------------------------------------

    /**
     * Gives local rows that match one already in the account the account's server ID, so the
     * first sync merges them instead of uploading duplicates (e.g. the default categories and
     * list every phone starts with, or the same product saved on two phones before sign-in).
     *
     * - Lists and categories match by name; the account's version wins.
     * - Items match by product (`product_hash`), or by name within the same list when they have
     *   no link; the newer edit wins, as in any sync.
     *
     * Returns the error if the account's data couldn't be read.
     */
    private suspend fun adoptServerIds(): ApiError? {
        val lists = linkedMapOf<String, WishlistDto>()
        val categories = linkedMapOf<String, CategoryDto>()
        val items = linkedMapOf<String, ItemDto>()
        var cursor = 0L
        while (true) {
            val page = when (val result = remote.changes(cursor, PAGE_SIZE)) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> return result.error
            }
            page.lists.forEach { lists[it.id] = it }
            page.categories.forEach { categories[it.id] = it }
            page.items.forEach { items[it.id] = it }
            cursor = page.nextCursor
            if (!page.hasMore) break
        }

        db.withTransaction {
            val freeLists = lists.values.filter { it.deletedAt == null }.toMutableList()
            for (local in db.wishlistDao.getPending()) {
                if (local.uuid in lists) continue
                val match = freeLists.firstOrNull { sameName(it.name, local.name) } ?: continue
                freeLists.remove(match)
                db.wishlistDao.setUuid(local.id, match.id)
                applyList(match, force = true)
            }

            val freeCategories = categories.values.filter { it.deletedAt == null }.toMutableList()
            for (local in db.categoryDao.getPending()) {
                val id = local.id ?: continue
                if (local.uuid in categories) continue
                val match = freeCategories.firstOrNull { sameName(it.name, local.name) } ?: continue
                freeCategories.remove(match)
                db.categoryDao.setUuid(id, match.id)
                applyCategory(match, force = true)
            }

            val listUuids = db.wishlistDao.getAll().associate { it.id to it.uuid }
            val freeItems = items.values.filter { it.deletedAt == null }.toMutableList()
            for (local in db.itemDao.getPending()) {
                val id = local.id ?: continue
                if (local.uuid in items) continue
                val match = freeItems.firstOrNull { server ->
                    if (local.productHash != null) {
                        server.productHash == local.productHash
                    } else {
                        server.url == null && local.link.isBlank() &&
                            server.listId == listUuids[local.listId] && sameName(server.name, local.name)
                    }
                } ?: continue
                freeItems.remove(match)
                db.itemDao.setUuid(id, match.id) // still pending: the upload settles which version wins
            }
        }
        return null
    }

    private fun sameName(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

    /** Replaces the single price point of each newly downloaded item with its server history. */
    private suspend fun downloadHistoryOfNewItems() {
        for (uuid in newItems) {
            val points = when (val result = remote.itemHistory(uuid)) {
                is ApiResult.Success -> result.value
                is ApiResult.Failure -> {
                    Log.w(TAG, "Couldn't download the price history of $uuid: ${result.error}")
                    continue
                }
            }
            if (points.isEmpty()) continue
            db.withTransaction {
                val id = db.itemDao.getByUuid(uuid)?.id ?: return@withTransaction
                db.priceHistoryDao.deleteForItem(id)
                db.priceHistoryDao.insertAll(points.map { PriceHistoryEntity(itemId = id, price = it.price, recordedAt = it.recordedAt) })
            }
        }
        newItems.clear()
    }

    private class Counter(var uploaded: Int = 0, var rejected: Int = 0)

    /**
     * Handles one upload result. Returns the error that should stop the sync, or null to go on
     * (success, or a rejection of this one row).
     */
    private suspend fun <T> handle(result: ApiResult<T>, what: String, counter: Counter, onSuccess: suspend (T) -> Unit): ApiError? =
        when (result) {
            is ApiResult.Success -> {
                onSuccess(result.value)
                counter.uploaded++
                null
            }
            is ApiResult.Failure -> when (val error = result.error) {
                is ApiError.Rejected, is ApiError.NotFound -> {
                    Log.w(TAG, "Server rejected $what: $error")
                    counter.rejected++
                    null
                }
                else -> error
            }
        }

    // --- Push ----------------------------------------------------------------------------------

    private suspend fun pushLists(counter: Counter): ApiError? {
        for (list in db.wishlistDao.getPending()) {
            handle(remote.putList(list.uuid, list.toBody()), "list ${list.uuid}", counter) { result ->
                db.withTransaction {
                    if (result.applied) db.wishlistDao.markSynced(list.id, list.updatedAt)
                    else if (db.wishlistDao.getEntity(list.id)?.updatedAt == list.updatedAt) applyList(result.entity, force = true)
                }
            }?.let { return it }
        }
        return null
    }

    private suspend fun pushCategories(counter: Counter): ApiError? {
        for (category in db.categoryDao.getPending()) {
            val id = category.id ?: continue
            handle(remote.putCategory(category.uuid, category.toBody()), "category ${category.uuid}", counter) { result ->
                db.withTransaction {
                    if (result.applied) db.categoryDao.markSynced(id, category.updatedAt)
                    else if (db.categoryDao.getEntity(id)?.updatedAt == category.updatedAt) applyCategory(result.entity, force = true)
                }
            }?.let { return it }
        }
        return null
    }

    private suspend fun pushItems(counter: Counter): ApiError? {
        for (row in db.itemDao.getPendingForUpload()) {
            val item = row.item
            val id = item.id ?: continue
            val listUuid = row.listUuid
            if (listUuid == null) {
                Log.w(TAG, "Item ${item.uuid} is in a list that no longer exists; not uploaded")
                counter.rejected++
                continue
            }
            handle(remote.putItem(item.uuid, item.toBody(listUuid, row.categoryUuid)), "item ${item.uuid}", counter) { result ->
                db.withTransaction {
                    val server = result.entity
                    val current = db.itemDao.getEntity(id)
                    val unchangedSince = current?.updatedAt == item.updatedAt && current.priceUpdatedAt == item.priceUpdatedAt
                    when {
                        // Both groups of fields are ours: nothing new to take.
                        result.applied && server.updatedAt == item.updatedAt &&
                            (server.priceUpdatedAt ?: server.updatedAt) == item.priceUpdatedAt ->
                            db.itemDao.markSynced(id, item.updatedAt, item.priceUpdatedAt)
                        // The server kept a newer group (all of it, or e.g. a price it found):
                        // its row is the merge, take it unless the item was edited meanwhile.
                        unchangedSince -> applyItem(server, force = true)
                    }
                }
            }?.let { return it }
        }
        return null
    }

    /**
     * Reports the prices this phone read, oldest first, in batches. A batch the server rejects
     * outright is dropped (retrying can't help); a retryable failure leaves the rest queued.
     */
    private suspend fun pushPriceObservations(): ApiError? {
        while (true) {
            val batch = db.syncDao.getObservations(OBSERVATION_BATCH)
            if (batch.isEmpty()) return null
            val dtos = batch.map { PriceObservationDto(it.itemUuid, it.price, it.currency, it.checkedAt, it.source, it.status) }
            when (val result = remote.reportPrices(dtos)) {
                is ApiResult.Success -> db.syncDao.removeObservations(batch.map { it.id })
                is ApiResult.Failure -> {
                    if (result.error.isRetryable) return result.error
                    Log.w(TAG, "Price observations rejected: ${result.error}")
                    db.syncDao.removeObservations(batch.map { it.id })
                }
            }
        }
    }

    private suspend fun pushDeletions(counter: Counter): ApiError? {
        for (deletion in db.syncDao.getDeletions()) {
            val result = when (SyncEntityType.valueOf(deletion.entityType)) {
                SyncEntityType.LIST -> remote.deleteList(deletion.uuid, deletion.deletedAt)
                SyncEntityType.CATEGORY -> remote.deleteCategory(deletion.uuid, deletion.deletedAt)
                SyncEntityType.ITEM -> remote.deleteItem(deletion.uuid, deletion.deletedAt)
            }
            // A rejected delete can't succeed later either, so it's dropped like a done one.
            val error = handle(result, "delete of ${deletion.entityType} ${deletion.uuid}", counter) {}
            if (error != null) return error
            db.syncDao.removeDeletion(deletion.entityType, deletion.uuid)
        }
        return null
    }

    // --- Pull ----------------------------------------------------------------------------------

    /** Lists and categories first: items refer to them. Runs inside the page's transaction. */
    private suspend fun apply(page: ChangesResponse) {
        page.lists.forEach { applyList(it) }
        page.categories.forEach { applyCategory(it) }
        page.items.forEach { applyItem(it) }
    }

    /**
     * Whether the local side wins over a server version from [serverUpdatedAt]: a pending local
     * edit or delete that is newer. A server version that wins cancels a pending local delete.
     * [force] skips the check (used when the server refused our upload as older).
     */
    private suspend fun localWins(
        type: SyncEntityType,
        uuid: String,
        localStatus: String?,
        localUpdatedAt: Long?,
        serverUpdatedAt: Long,
        force: Boolean,
    ): Boolean {
        if (force) return false
        val deletion = db.syncDao.getDeletion(type.name, uuid)
        if (deletion != null) {
            if (deletion.deletedAt > serverUpdatedAt) return true
            db.syncDao.removeDeletion(type.name, uuid)
        }
        return localStatus == SyncStatus.PENDING.name && localUpdatedAt != null && localUpdatedAt > serverUpdatedAt
    }

    private suspend fun applyList(dto: WishlistDto, force: Boolean = false) {
        val dao = db.wishlistDao
        val local = dao.getByUuid(dto.id)
        if (localWins(SyncEntityType.LIST, dto.id, local?.syncStatus, local?.updatedAt, dto.updatedAt, force)) return
        when {
            dto.deletedAt == null -> if (local == null) dao.insert(dto.toEntity(null)) else dao.update(dto.toEntity(local))
            local == null -> Unit
            // This phone's default list can't be deleted; it's uploaded again instead.
            local.id == Wishlist.DEFAULT_ID ->
                dao.update(local.copy(updatedAt = maxOf(clock.now(), dto.updatedAt + 1), syncStatus = SyncStatus.PENDING.name))
            else -> {
                db.itemDao.deleteByList(local.id) // the server deleted the list's items too
                dao.delete(local.id)
            }
        }
    }

    private suspend fun applyCategory(dto: CategoryDto, force: Boolean = false) {
        val dao = db.categoryDao
        val local = dao.getByUuid(dto.id)
        if (localWins(SyncEntityType.CATEGORY, dto.id, local?.syncStatus, local?.updatedAt, dto.updatedAt, force)) return
        when {
            dto.deletedAt == null -> if (local == null) dao.insert(dto.toEntity(null)) else dao.update(dto.toEntity(local))
            local?.id == null -> Unit
            else -> {
                // The deleting phone moved its items and uploads those moves; until they arrive,
                // park any items here in another category. Keep the last category.
                val fallback = dao.firstIdOtherThan(local.id) ?: return
                db.itemDao.moveCategoryLocally(local.id, fallback)
                dao.delete(local.id)
            }
        }
    }

    /**
     * Takes the server's item, merging with a pending local edit per group of fields: the user's
     * fields go by `updatedAt`, the price fields by `priceUpdatedAt` (as on the server). So an
     * offline rename keeps a price the server found meanwhile, and a price typed here keeps a
     * rename from another device. [force] takes the server's row whole.
     */
    private suspend fun applyItem(dto: ItemDto, force: Boolean = false) {
        val dao = db.itemDao
        val local = dao.getByUuid(dto.id)
        var localUser = false
        var localPrice = false
        if (!force) {
            val deletion = db.syncDao.getDeletion(SyncEntityType.ITEM.name, dto.id)
            if (deletion != null) {
                if (deletion.deletedAt > dto.updatedAt) return
                db.syncDao.removeDeletion(SyncEntityType.ITEM.name, dto.id)
            }
            if (local?.syncStatus == SyncStatus.PENDING.name) {
                localUser = local.updatedAt > dto.updatedAt
                localPrice = local.priceUpdatedAt > (dto.priceUpdatedAt ?: dto.updatedAt)
            }
        }
        if (localUser && localPrice) return
        if (dto.deletedAt != null) {
            if (localUser) return // the newer local edit brings it back on upload
            local?.id?.let { dao.delete(it) } // price history goes with it (FK cascade)
            return
        }
        val listId = db.wishlistDao.getByUuid(dto.listId)?.id ?: Wishlist.DEFAULT_ID
        val categoryId = dto.categoryId?.let { db.categoryDao.getByUuid(it)?.id }
            ?: local?.categoryId
            ?: db.categoryDao.firstIdOtherThan(-1)
            ?: 0
        var entity = dto.toEntity(local, listId, categoryId)
        if (local != null && (localUser || localPrice)) {
            if (localUser) entity = entity.withUserFieldsOf(local)
            if (localPrice) entity = entity.withPriceFieldsOf(local)
            entity = entity.copy(syncStatus = SyncStatus.PENDING.name) // our part still has to go up
        }
        if (local == null) {
            val id = dao.insert(entity)
            db.priceHistoryDao.insert(PriceHistoryEntity(itemId = id, price = entity.price, recordedAt = entity.priceUpdatedAt))
            newItems += dto.id
        } else {
            dao.update(entity)
            if (local.price != entity.price) {
                db.priceHistoryDao.insert(PriceHistoryEntity(itemId = local.id!!, price = entity.price, recordedAt = entity.priceUpdatedAt))
            }
        }
    }

    private companion object {
        /** Price observations per request (the server takes at most 50). */
        const val OBSERVATION_BATCH = 50
        const val TAG = "SyncEngine"
        const val PAGE_SIZE = 500
    }
}
