package com.sbdev.project.wishvault.data.sync

import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.CategoryBody
import com.sbdev.project.wishvault.data.remote.CategoryDto
import com.sbdev.project.wishvault.data.remote.ChangesResponse
import com.sbdev.project.wishvault.data.remote.ItemBody
import com.sbdev.project.wishvault.data.remote.ItemDto
import com.sbdev.project.wishvault.data.remote.PriceObservationDto
import com.sbdev.project.wishvault.data.remote.PriceObservationsResult
import com.sbdev.project.wishvault.data.remote.PricePointDto
import com.sbdev.project.wishvault.data.remote.SyncRemote
import com.sbdev.project.wishvault.data.remote.UpsertResult
import com.sbdev.project.wishvault.data.remote.WishlistBody
import com.sbdev.project.wishvault.data.remote.WishlistDto
import java.io.IOException

/**
 * In-memory stand-in for the backend's sync API with the same rules: last-write-wins on
 * `updatedAt` (for items: the price fields on `priceUpdatedAt`, the rest on `updatedAt`), tombstones, deleting a list deletes its items, items need a known list and
 * category, and a change feed ordered by a sequence number.
 */
class FakeSyncServer : SyncRemote {
    val lists = linkedMapOf<String, WishlistDto>()
    val categories = linkedMapOf<String, CategoryDto>()
    val items = linkedMapOf<String, ItemDto>()
    val calls = mutableListOf<String>()

    /** Price points per item, as `/items/{id}/history` returns them. */
    val history = mutableMapOf<String, List<PricePointDto>>()
    private var seq = 0L

    /** Fails every call with this error while set. */
    var failWith: ApiError? = null

    /** Called before each PUT is applied (to simulate an edit during the upload). */
    var beforePut: suspend (id: String) -> Unit = {}

    /** Called before each [changes] call with its cursor (e.g. to fail one page). */
    var beforeChanges: (since: Long) -> Unit = {}

    /** Overrides the client's page size for [changes] (to test paging). */
    var pageSizeOverride: Int? = null

    private fun next() = ++seq

    // --- Server-side writes, for arranging tests ---

    fun serverList(id: String, name: String, updatedAt: Long, deletedAt: Long? = null) {
        lists[id] = WishlistDto(id, name, "🎁", 0, createdAt = updatedAt, updatedAt = updatedAt, deletedAt = deletedAt, changeSeq = next())
        if (deletedAt != null) {
            items.values.filter { it.listId == id && it.deletedAt == null }.forEach {
                items[it.id] = it.copy(deletedAt = deletedAt, updatedAt = deletedAt, changeSeq = next())
            }
        }
    }

    fun serverCategory(id: String, name: String, updatedAt: Long, deletedAt: Long? = null) {
        categories[id] = CategoryDto(id, name, 1, 2, "other", updatedAt, updatedAt, deletedAt, next())
    }

    fun serverItem(id: String, listId: String, name: String, price: Double, updatedAt: Long, categoryId: String? = null, deletedAt: Long? = null) {
        items[id] = ItemDto(
            id = id, listId = listId, categoryId = categoryId, name = name, note = "", priority = 1, currentPrice = price,
            status = "ACTIVE", isPurchased = false, createdAt = updatedAt, updatedAt = updatedAt, priceUpdatedAt = updatedAt,
            deletedAt = deletedAt, changeSeq = next(),
        )
    }

    /** A price check on the server: only the price fields and their time change. */
    fun serverPrice(id: String, price: Double, at: Long) {
        val item = items.getValue(id)
        items[id] = item.copy(currentPrice = price, previousPrice = item.currentPrice, priceUpdatedAt = at, changeSeq = next())
    }

    // --- SyncRemote ---

    private inline fun <T> call(name: String, block: () -> ApiResult<T>): ApiResult<T> {
        calls += name
        failWith?.let { return ApiResult.Failure(it) }
        return block()
    }

    override suspend fun putList(id: String, body: WishlistBody): ApiResult<UpsertResult<WishlistDto>> {
        beforePut(id)
        return call("PUT list ${body.name}") {
            val existing = lists[id]
            val applied = existing == null || existing.updatedAt < body.updatedAt
            if (applied) {
                lists[id] = WishlistDto(id, body.name, body.emoji, body.sortIndex, body.createdAt, body.updatedAt, body.deletedAt, next())
            }
            ApiResult.Success(UpsertResult(applied, lists.getValue(id)))
        }
    }

    override suspend fun putCategory(id: String, body: CategoryBody): ApiResult<UpsertResult<CategoryDto>> {
        beforePut(id)
        return call("PUT category ${body.name}") {
            val existing = categories[id]
            val applied = existing == null || existing.updatedAt < body.updatedAt
            if (applied) {
                categories[id] = CategoryDto(
                    id, body.name, body.color, body.background, body.icon, body.createdAt, body.updatedAt, body.deletedAt, next(),
                )
            }
            ApiResult.Success(UpsertResult(applied, categories.getValue(id)))
        }
    }

    override suspend fun putItem(id: String, body: ItemBody): ApiResult<UpsertResult<ItemDto>> {
        beforePut(id)
        return call("PUT item ${body.name}") {
            if (body.listId !in lists) return@call ApiResult.Failure(ApiError.Rejected(422, "Unknown list", null))
            if (body.categoryId != null && body.categoryId !in categories) {
                return@call ApiResult.Failure(ApiError.Rejected(422, "Unknown category", null))
            }
            if (body.name.isBlank()) return@call ApiResult.Failure(ApiError.Rejected(422, "name must not be blank", null))
            val existing = items[id]
            val bodyPriceAt = body.priceUpdatedAt ?: body.updatedAt
            val userFields = existing == null || existing.updatedAt < body.updatedAt
            val priceFields = existing == null || (
                (existing.priceUpdatedAt ?: existing.updatedAt) < bodyPriceAt && (userFields || existing.deletedAt == null)
            )
            if (userFields || priceFields) {
                val fromBody = ItemDto(
                    id = id, listId = body.listId, categoryId = body.categoryId, name = body.name, note = body.note,
                    url = body.url, normalizedUrl = body.normalizedUrl, productHash = body.productHash, imageUrl = body.imageUrl,
                    priority = body.priority, currentPrice = body.currentPrice, initialPrice = body.initialPrice,
                    previousPrice = body.previousPrice, targetPrice = body.targetPrice, currency = body.currency,
                    status = body.status, isPurchased = body.isPurchased, purchasedAt = body.purchasedAt,
                    targetDate = body.targetDate, createdAt = body.createdAt, updatedAt = body.updatedAt,
                    priceUpdatedAt = bodyPriceAt, deletedAt = body.deletedAt, changeSeq = next(),
                )
                val users = if (userFields) fromBody else existing!!.copy(changeSeq = fromBody.changeSeq)
                items[id] = if (priceFields) {
                    users.copy(
                        currentPrice = fromBody.currentPrice, initialPrice = fromBody.initialPrice,
                        previousPrice = fromBody.previousPrice, priceUpdatedAt = bodyPriceAt,
                    )
                } else {
                    users.copy(
                        currentPrice = existing!!.currentPrice, initialPrice = existing.initialPrice,
                        previousPrice = existing.previousPrice, priceUpdatedAt = existing.priceUpdatedAt,
                    )
                }
            }
            ApiResult.Success(UpsertResult(userFields || priceFields, items.getValue(id)))
        }
    }

    override suspend fun deleteList(id: String, deletedAt: Long): ApiResult<Unit> = call("DELETE list $id") {
        val existing = lists[id]
        if (existing != null && existing.updatedAt < deletedAt) serverList(id, existing.name, deletedAt, deletedAt)
        ApiResult.Success(Unit)
    }

    override suspend fun deleteCategory(id: String, deletedAt: Long): ApiResult<Unit> = call("DELETE category $id") {
        val existing = categories[id]
        if (existing != null && existing.updatedAt < deletedAt) {
            categories[id] = existing.copy(updatedAt = deletedAt, deletedAt = deletedAt, changeSeq = next())
        }
        ApiResult.Success(Unit)
    }

    override suspend fun deleteItem(id: String, deletedAt: Long): ApiResult<Unit> = call("DELETE item $id") {
        val existing = items[id]
        if (existing != null && existing.updatedAt < deletedAt) {
            items[id] = existing.copy(updatedAt = deletedAt, deletedAt = deletedAt, changeSeq = next())
        }
        ApiResult.Success(Unit)
    }

    override suspend fun changes(since: Long, limit: Int?): ApiResult<ChangesResponse> {
        beforeChanges(since)
        return changesPage(since, limit)
    }

    private fun changesPage(since: Long, limit: Int?): ApiResult<ChangesResponse> = call("GET changes $since") {
        val max = pageSizeOverride ?: limit ?: 500
        val all = (lists.values.map { it.changeSeq to it } + categories.values.map { it.changeSeq to it } + items.values.map { it.changeSeq to it })
            .filter { it.first > since }
            .sortedBy { it.first }
        val page = all.take(max)
        val cursor = page.lastOrNull()?.first ?: since
        ApiResult.Success(
            ChangesResponse(
                lists = page.mapNotNull { it.second as? WishlistDto },
                categories = page.mapNotNull { it.second as? CategoryDto },
                items = page.mapNotNull { it.second as? ItemDto },
                nextCursor = cursor,
                hasMore = all.size > max,
            )
        )
    }

    override suspend fun itemHistory(id: String, limit: Int?): ApiResult<List<PricePointDto>> = call("GET history $id") {
        if (id !in items) ApiResult.Failure(ApiError.NotFound("No such item", null))
        else ApiResult.Success(history[id].orEmpty())
    }

    /** Price observations received, in order. */
    val observations = mutableListOf<PriceObservationDto>()

    override suspend fun reportPrices(observations: List<PriceObservationDto>): ApiResult<PriceObservationsResult> =
        call("POST observations ${observations.size}") {
            this.observations += observations
            ApiResult.Success(PriceObservationsResult(observations.size))
        }

    companion object {
        val offline = ApiError.Network(IOException("offline"))
    }
}
