package com.sbdev.example.mywishlist.domain.repository

import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.model.WishListItem
import kotlinx.coroutines.flow.Flow

interface WishListRepository {

    suspend fun upsertItem(item: WishListItem)

    suspend fun deleteItem(item: WishListItem)

    fun getWishList(): Flow<List<WishListItemWithCategory>>

    fun getFilteredWishList(categoryIds: Array<Long>): Flow<List<WishListItemWithCategory>>

    fun getSearchedWishList(searchText: String): Flow<List<WishListItemWithCategory>>

    suspend fun getWishListItem(id: Int): WishListItemWithCategory?

}