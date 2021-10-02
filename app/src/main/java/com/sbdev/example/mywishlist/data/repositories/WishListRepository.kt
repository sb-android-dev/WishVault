package com.sbdev.example.mywishlist.data.repositories

import com.sbdev.example.mywishlist.data.db.WishListDatabase
import com.sbdev.example.mywishlist.data.db.entities.WishListItem

class WishListRepository(private val db: WishListDatabase) {

    suspend fun upsert(item: WishListItem) = db.getWishListDao().upsert(item)

    suspend fun delete(item: WishListItem) = db.getWishListDao().delete(item)

    fun getWishList() = db.getWishListDao().getWishList()

    fun getFilteredWishList(categoryIds: Array<Long>) = db.getWishListDao().getFilteredWishList(categoryIds)

    fun getCategoryList() = db.getCategoryListDao().getCategoryList()

    fun getWishListItem(itemId: Int) = db.getWishListDao().getWishListItem(itemId)
}