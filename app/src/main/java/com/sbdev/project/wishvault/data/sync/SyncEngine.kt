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

    /** The local data belongs to another account; nothing was synced (handled by sign-in, 4.2.3). */
    data object OtherAccount : SyncOutcome
    data class Failed(val error: ApiError) : SyncOutcome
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
 */
@Singleton
class SyncEngine @Inject constructor(
    private val db: WishlistDatabase,
    private val remote: SyncRemote,
    private val auth: AuthRepository,
    private val clock: Clock,
) {
    private val mutex = Mutex()

    suspend fun sync(): SyncOutcome = mutex.withLock {
        val uid = auth.currentUser.value?.uid ?: return SyncOutcome.NotSignedIn
        val state = db.syncDao.getState() ?: SyncStateEntity()
        if (state.accountUid != null && state.accountUid != uid) return SyncOutcome.OtherAccount
        if (state.accountUid == null) db.syncDao.setState(state.copy(accountUid = uid))

        val push = Counter()
        val failure = pushLists(push) ?: pushCategories(push) ?: pushItems(push) ?: pushDeletions(push)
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
            cursor = page.nextCursor
            if (!page.hasMore) break
        }
        SyncOutcome.Synced(push.uploaded, downloaded, push.rejected)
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
                    if (result.applied) db.itemDao.markSynced(id, item.updatedAt)
                    else if (db.itemDao.getEntity(id)?.updatedAt == item.updatedAt) applyItem(result.entity, force = true)
                }
            }?.let { return it }
        }
        return null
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

    private suspend fun applyItem(dto: ItemDto, force: Boolean = false) {
        val dao = db.itemDao
        val local = dao.getByUuid(dto.id)
        if (localWins(SyncEntityType.ITEM, dto.id, local?.syncStatus, local?.updatedAt, dto.updatedAt, force)) return
        if (dto.deletedAt != null) {
            local?.id?.let { dao.delete(it) } // price history goes with it (FK cascade)
            return
        }
        val listId = db.wishlistDao.getByUuid(dto.listId)?.id ?: Wishlist.DEFAULT_ID
        val categoryId = dto.categoryId?.let { db.categoryDao.getByUuid(it)?.id }
            ?: local?.categoryId
            ?: db.categoryDao.firstIdOtherThan(-1)
            ?: 0
        val entity = dto.toEntity(local, listId, categoryId)
        if (local == null) {
            val id = dao.insert(entity)
            db.priceHistoryDao.insert(PriceHistoryEntity(itemId = id, price = entity.price, recordedAt = entity.updatedAt))
        } else {
            dao.update(entity)
            if (local.price != entity.price) {
                db.priceHistoryDao.insert(PriceHistoryEntity(itemId = local.id!!, price = entity.price, recordedAt = entity.updatedAt))
            }
        }
    }

    private companion object {
        const val TAG = "SyncEngine"
        const val PAGE_SIZE = 500
    }
}
