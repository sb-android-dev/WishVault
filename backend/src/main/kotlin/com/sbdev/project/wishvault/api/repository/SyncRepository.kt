package com.sbdev.project.wishvault.api.repository

import com.sbdev.project.wishvault.api.db.Categories
import com.sbdev.project.wishvault.api.db.PriceHistory
import com.sbdev.project.wishvault.api.db.SyncedTable
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.WishlistItems
import com.sbdev.project.wishvault.api.db.Wishlists
import com.sbdev.project.wishvault.api.db.query
import com.sbdev.project.wishvault.api.model.ApiException
import com.sbdev.project.wishvault.api.model.CategoryDto
import com.sbdev.project.wishvault.api.model.ChangesResponse
import com.sbdev.project.wishvault.api.model.ItemDto
import com.sbdev.project.wishvault.api.model.PricePointDto
import com.sbdev.project.wishvault.api.model.UpsertResult
import com.sbdev.project.wishvault.api.model.WishlistDto
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.OffsetDateTime
import kotlin.uuid.Uuid

/**
 * Owner-scoped reads and writes for everything the app syncs.
 *
 * Every write first locks the caller's `users` row, so one user's writes are serialised, and the
 * change feed takes a shared lock on the same row. That closes the classic gap of sequence-based
 * cursors: a transaction that drew a lower `change_seq` but commits later could otherwise be
 * skipped by a reader that already moved past it. Anything else that writes these tables (the
 * price sweep) must take the same lock.
 */
class SyncRepository(private val db: Database) {

    // Lists

    suspend fun upsertList(uid: String, id: Uuid, list: ValidList): UpsertResult<WishlistDto> = db.query {
        lockUser(uid)
        val applied = lastWriteWins(Wishlists, uid, id, list.updatedAt) {
            it[name] = list.name
            it[emoji] = list.emoji
            it[sortIndex] = list.sortIndex
            it[createdAt] = list.createdAt
            it[updatedAt] = list.updatedAt
            it[deletedAt] = list.deletedAt
        }
        if (applied && list.deletedAt != null) tombstoneItemsOf(id, list.deletedAt)
        UpsertResult(applied, Wishlists.byId(id).toListDto())
    }

    /** Deleting a list also deletes its items, as the app does. */
    suspend fun deleteList(uid: String, id: Uuid, at: OffsetDateTime) = db.query {
        lockUser(uid)
        if (tombstone(Wishlists, uid, id, at)) tombstoneItemsOf(id, at)
    }

    // Categories

    suspend fun upsertCategory(uid: String, id: Uuid, category: ValidCategory): UpsertResult<CategoryDto> = db.query {
        lockUser(uid)
        val applied = lastWriteWins(Categories, uid, id, category.updatedAt) {
            it[name] = category.name
            it[color] = category.color
            it[background] = category.background
            it[icon] = category.icon
            it[createdAt] = category.createdAt
            it[updatedAt] = category.updatedAt
            it[deletedAt] = category.deletedAt
        }
        UpsertResult(applied, Categories.byId(id).toCategoryDto())
    }

    /** Items keep their category; the app moves them elsewhere and syncs those edits itself. */
    suspend fun deleteCategory(uid: String, id: Uuid, at: OffsetDateTime) = db.query {
        lockUser(uid)
        tombstone(Categories, uid, id, at)
    }

    // Items

    /**
     * Two groups of fields, each won by its own edit time: the price fields by `priceUpdatedAt`,
     * everything else by `updatedAt`. So an offline rename keeps a newer price the server found
     * meanwhile, and a late offline edit doesn't roll that price back.
     */
    suspend fun upsertItem(uid: String, id: Uuid, item: ValidItem): UpsertResult<ItemDto> = db.query {
        lockUser(uid)
        requireOwned(Wishlists, uid, item.listId) { "Unknown list ${item.listId}; sync the list first" }
        item.categoryId?.let { requireOwned(Categories, uid, it) { "Unknown category $it; sync the category first" } }

        val old = WishlistItems.select(
            WishlistItems.currentPrice, WishlistItems.userId, WishlistItems.productHash,
            WishlistItems.updatedAt, WishlistItems.priceUpdatedAt, WishlistItems.deletedAt,
        )
            .where { WishlistItems.id eq id }
            .forUpdate()
            .singleOrNull()
        // A UUID collision with another user's row: practically impossible, never overwritten.
        if (old != null && old[WishlistItems.userId] != uid) throw ApiException(HttpStatusCode.Conflict, "This ID is already in use")
        val oldPrice = old?.get(WishlistItems.currentPrice)
        val userFields = old == null || old[WishlistItems.updatedAt].isBefore(item.updatedAt)
        // A deleted item stays deleted: only an edit that wins the user fields brings it back.
        val priceFields = old == null || (
            old[WishlistItems.priceUpdatedAt].isBefore(item.priceUpdatedAt) && (userFields || old[WishlistItems.deletedAt] == null)
        )
        // Stock is the product's: an item now pointing at another product starts unknown.
        val productChanged = old != null && old[WishlistItems.productHash] != item.productHash

        val write: WishlistItems.(UpdateBuilder<*>) -> Unit = {
            if (userFields) writeUserFields(it, item, productChanged)
            if (priceFields) {
                it[currentPrice] = item.currentPrice
                it[initialPrice] = item.initialPrice
                it[previousPrice] = item.previousPrice
                it[priceUpdatedAt] = item.priceUpdatedAt
            }
        }
        when {
            old == null -> WishlistItems.insert {
                it[WishlistItems.id] = id
                it[WishlistItems.userId] = uid
                WishlistItems.write(it)
            }
            userFields || priceFields -> WishlistItems.update({ WishlistItems.id eq id }) { WishlistItems.write(it) }
        }
        val applied = userFields || priceFields
        // Every new price the app reports becomes a point on the item's price chart.
        val newPrice = item.currentPrice
        if (priceFields && newPrice != null && (oldPrice == null || oldPrice.compareTo(newPrice) != 0)) {
            PriceHistory.insert {
                it[itemId] = id
                it[price] = newPrice
                it[recordedAt] = item.priceUpdatedAt
            }
        }
        UpsertResult(applied, WishlistItems.byId(id).toItemDto())
    }

    private fun WishlistItems.writeUserFields(it: UpdateBuilder<*>, item: ValidItem, productChanged: Boolean) {
        it[listId] = item.listId
        it[categoryId] = item.categoryId
        it[name] = item.name
        it[note] = item.note
        it[url] = item.url
        it[normalizedUrl] = item.normalizedUrl
        it[productHash] = item.productHash
        it[imageUrl] = item.imageUrl
        it[priority] = item.priority
        it[targetPrice] = item.targetPrice
        it[currency] = item.currency
        it[status] = item.status.name
        it[isPurchased] = item.isPurchased
        it[purchasedAt] = item.purchasedAt
        it[targetDate] = item.targetDate
        it[createdAt] = item.createdAt
        it[updatedAt] = item.updatedAt
        it[deletedAt] = item.deletedAt
        if (productChanged) it[stockStatus] = null
    }

    suspend fun deleteItem(uid: String, id: Uuid, at: OffsetDateTime) = db.query {
        lockUser(uid)
        tombstone(WishlistItems, uid, id, at)
    }

    /** Price points of one of the caller's items, oldest first; null if there is no such item. */
    suspend fun history(uid: String, itemId: Uuid, limit: Int): List<PricePointDto>? = db.query {
        val owned = !WishlistItems.select(WishlistItems.id)
            .where { (WishlistItems.id eq itemId) and (WishlistItems.userId eq uid) }
            .empty()
        if (!owned) return@query null
        PriceHistory.selectAll()
            .where { PriceHistory.itemId eq itemId }
            .orderBy(PriceHistory.recordedAt to SortOrder.DESC, PriceHistory.id to SortOrder.DESC)
            .limit(limit)
            .map { PricePointDto(it[PriceHistory.price].toDouble(), it[PriceHistory.recordedAt].toMillis()) }
            .reversed()
    }

    // Change feed

    /**
     * The caller's rows with `change_seq > since`, at most [limit] per kind. When any kind is cut
     * off, the others are trimmed to the same cursor so nothing in between is skipped.
     */
    suspend fun changes(uid: String, since: Long, limit: Int): ChangesResponse = db.query {
        lockUser(uid, share = true)
        val lists = Wishlists.changedSince(uid, since, limit).map { it.toListDto() }
        val categories = Categories.changedSince(uid, since, limit).map { it.toCategoryDto() }
        val items = WishlistItems.changedSince(uid, since, limit).map { it.toItemDto() }

        val truncated = listOf(lists.map { it.changeSeq }, categories.map { it.changeSeq }, items.map { it.changeSeq })
            .filter { it.size >= limit }
        if (truncated.isEmpty()) {
            val newest = (lists.map { it.changeSeq } + categories.map { it.changeSeq } + items.map { it.changeSeq })
                .maxOrNull() ?: since
            ChangesResponse(lists, categories, items, nextCursor = newest, hasMore = false)
        } else {
            val cutoff = truncated.minOf { it.last() }
            ChangesResponse(
                lists = lists.filter { it.changeSeq <= cutoff },
                categories = categories.filter { it.changeSeq <= cutoff },
                items = items.filter { it.changeSeq <= cutoff },
                nextCursor = cutoff,
                hasMore = true,
            )
        }
    }

    // Helpers

    private fun lockUser(uid: String, share: Boolean = false) {
        val option = if (share) ForUpdateOption.PostgreSQL.ForShare else ForUpdateOption.ForUpdate
        Users.select(Users.id).where { Users.id eq uid }.forUpdate(option).singleOrNull()
            ?: throw ApiException(HttpStatusCode.NotFound, "No account for this user")
    }

    /**
     * Inserts the row, or updates it when [updatedAt] is newer than the stored version.
     * Returns whether anything was written.
     */
    private fun <T : SyncedTable> lastWriteWins(
        table: T,
        uid: String,
        id: Uuid,
        updatedAt: OffsetDateTime,
        write: T.(UpdateBuilder<*>) -> Unit,
    ): Boolean {
        val existing = table.select(table.userId, table.updatedAt)
            .where { table.id eq id }
            .forUpdate()
            .singleOrNull()
        return when {
            existing == null -> {
                table.insert {
                    it[table.id] = id
                    it[table.userId] = uid
                    table.write(it)
                }
                true
            }
            // A UUID collision with another user's row: practically impossible, never overwritten.
            existing[table.userId] != uid -> throw ApiException(HttpStatusCode.Conflict, "This ID is already in use")
            !existing[table.updatedAt].isBefore(updatedAt) -> false
            else -> {
                table.update({ table.id eq id }) { table.write(it) }
                true
            }
        }
    }

    /** Soft-deletes the caller's row unless a newer edit exists. Unknown IDs are a no-op. */
    private fun <T : SyncedTable> tombstone(table: T, uid: String, id: Uuid, at: OffsetDateTime): Boolean {
        val existing = table.select(table.userId, table.updatedAt)
            .where { table.id eq id }
            .forUpdate()
            .singleOrNull()
        if (existing == null || existing[table.userId] != uid || !existing[table.updatedAt].isBefore(at)) return false
        table.update({ table.id eq id }) {
            it[table.deletedAt] = at
            it[table.updatedAt] = at
        }
        return true
    }

    private fun tombstoneItemsOf(listId: Uuid, at: OffsetDateTime) {
        WishlistItems.update({
            (WishlistItems.listId eq listId) and WishlistItems.deletedAt.isNull() and (WishlistItems.updatedAt less at)
        }) {
            it[deletedAt] = at
            it[updatedAt] = at
        }
    }

    private fun requireOwned(table: SyncedTable, uid: String, id: Uuid, message: () -> String) {
        val owned = !table.select(table.id).where { (table.id eq id) and (table.userId eq uid) }.empty()
        if (!owned) throw ApiException(HttpStatusCode.UnprocessableEntity, message())
    }

    private fun SyncedTable.byId(id: Uuid): ResultRow = selectAll().where { this@byId.id eq id }.single()

    private fun SyncedTable.changedSince(uid: String, since: Long, limit: Int): List<ResultRow> =
        selectAll()
            .where { (userId eq uid) and (changeSeq greater since) }
            .orderBy(changeSeq)
            .limit(limit)
            .toList()
}

private fun ResultRow.toListDto() = WishlistDto(
    id = this[Wishlists.id].toString(),
    name = this[Wishlists.name],
    emoji = this[Wishlists.emoji],
    sortIndex = this[Wishlists.sortIndex],
    createdAt = this[Wishlists.createdAt].toMillis(),
    updatedAt = this[Wishlists.updatedAt].toMillis(),
    deletedAt = this[Wishlists.deletedAt]?.toMillis(),
    changeSeq = this[Wishlists.changeSeq],
)

private fun ResultRow.toCategoryDto() = CategoryDto(
    id = this[Categories.id].toString(),
    name = this[Categories.name],
    color = this[Categories.color],
    background = this[Categories.background],
    icon = this[Categories.icon],
    createdAt = this[Categories.createdAt].toMillis(),
    updatedAt = this[Categories.updatedAt].toMillis(),
    deletedAt = this[Categories.deletedAt]?.toMillis(),
    changeSeq = this[Categories.changeSeq],
)

private fun ResultRow.toItemDto() = ItemDto(
    id = this[WishlistItems.id].toString(),
    listId = this[WishlistItems.listId].toString(),
    categoryId = this[WishlistItems.categoryId]?.toString(),
    name = this[WishlistItems.name],
    note = this[WishlistItems.note],
    url = this[WishlistItems.url],
    normalizedUrl = this[WishlistItems.normalizedUrl],
    productHash = this[WishlistItems.productHash],
    imageUrl = this[WishlistItems.imageUrl],
    priority = this[WishlistItems.priority].toInt(),
    currentPrice = this[WishlistItems.currentPrice]?.toDouble(),
    initialPrice = this[WishlistItems.initialPrice]?.toDouble(),
    previousPrice = this[WishlistItems.previousPrice]?.toDouble(),
    targetPrice = this[WishlistItems.targetPrice]?.toDouble(),
    currency = this[WishlistItems.currency],
    status = this[WishlistItems.status],
    isPurchased = this[WishlistItems.isPurchased],
    purchasedAt = this[WishlistItems.purchasedAt]?.toMillis(),
    targetDate = this[WishlistItems.targetDate]?.toMillis(),
    // Only a check that read the page counts for devices: a failed one would make the phone treat
    // an item the server can't read (check_blocked) as just checked and put off checking it itself.
    lastCheckedAt = this[WishlistItems.lastCheckedAt]?.takeIf { this[WishlistItems.checkFailures] == 0 }?.toMillis(),
    checkBlocked = this[WishlistItems.checkBlocked],
    stockStatus = this[WishlistItems.stockStatus],
    createdAt = this[WishlistItems.createdAt].toMillis(),
    updatedAt = this[WishlistItems.updatedAt].toMillis(),
    priceUpdatedAt = this[WishlistItems.priceUpdatedAt].toMillis(),
    deletedAt = this[WishlistItems.deletedAt]?.toMillis(),
    changeSeq = this[WishlistItems.changeSeq],
)

internal fun OffsetDateTime.toMillis(): Long = toInstant().toEpochMilli()
