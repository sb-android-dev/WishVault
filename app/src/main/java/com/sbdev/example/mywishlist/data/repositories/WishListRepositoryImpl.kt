package com.sbdev.example.mywishlist.data.repositories

import com.sbdev.example.mywishlist.data.data_source.WishListDao
import com.sbdev.example.mywishlist.data.data_source.WishListDatabase
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.domain.repository.WishListRepository
import kotlinx.coroutines.flow.Flow

class WishListRepositoryImpl(
    private val dao: WishListDao
): WishListRepository {

    override suspend fun upsertItem(item: WishListItem) {
        dao.upsert(item)
    }

    override suspend fun deleteItem(item: WishListItem) {
        dao.delete(item)
    }

    override fun getWishList(): Flow<List<WishListItemWithCategory>> {
        return dao.getWishList()
    }

    override fun getFilteredWishList(categoryIds: Array<Long>): Flow<List<WishListItemWithCategory>> {
        return dao.getFilteredWishList(categoryIds)
    }

    override fun getSearchedWishList(searchText: String): Flow<List<WishListItemWithCategory>> {
        return dao.getSearchedWishList(searchText)
    }

    override suspend fun getWishListItem(id: Int): WishListItemWithCategory {
        return dao.getWishListItem(id)
    }

}