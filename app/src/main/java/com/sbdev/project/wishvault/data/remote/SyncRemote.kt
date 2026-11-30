package com.sbdev.project.wishvault.data.remote

/** The server calls the sync engine needs; implemented by [WishVaultApi]. */
interface SyncRemote {
    suspend fun putList(id: String, body: WishlistBody): ApiResult<UpsertResult<WishlistDto>>
    suspend fun putCategory(id: String, body: CategoryBody): ApiResult<UpsertResult<CategoryDto>>
    suspend fun putItem(id: String, body: ItemBody): ApiResult<UpsertResult<ItemDto>>
    suspend fun deleteList(id: String, deletedAt: Long): ApiResult<Unit>
    suspend fun deleteCategory(id: String, deletedAt: Long): ApiResult<Unit>
    suspend fun deleteItem(id: String, deletedAt: Long): ApiResult<Unit>
    suspend fun changes(since: Long, limit: Int? = null): ApiResult<ChangesResponse>
    suspend fun itemHistory(id: String, limit: Int? = null): ApiResult<List<PricePointDto>>
}
