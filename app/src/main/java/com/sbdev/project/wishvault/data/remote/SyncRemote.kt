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
    /** Prices this phone read, shared by the server with everyone tracking the product. */
    suspend fun reportPrices(observations: List<PriceObservationDto>): ApiResult<PriceObservationsResult>
}

/** The signed-in account on the server. */
fun interface AccountRemote {
    /** Deletes the account and all of its data on the server, then its Firebase sign-in account. */
    suspend fun deleteAccount(): ApiResult<Unit>
}

/** Price-check coordination with the server. */
interface PriceRemote {
    /** The account's items no phone has read the product of lately: the ones to check. */
    suspend fun dueItems(): ApiResult<DueItemsResponse>

    /** Takes the account's "Check prices" slot (once per 12 hours, shared by its devices). */
    suspend fun takeManualCheck(): ApiResult<ManualCheckResponse>

    /** A price check this phone finished, so the account's other phones show it. */
    suspend fun reportCheck(manual: Boolean, finishedAt: Long): ApiResult<Unit>

    /** The account's last price check and next "Check prices" slot. */
    suspend fun checkStatus(): ApiResult<PriceCheckStatusResponse>
}
