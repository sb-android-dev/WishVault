package com.sbdev.example.mywishlist.data.db

import androidx.lifecycle.LiveData
import androidx.room.*
import com.sbdev.example.mywishlist.data.db.entities.WishListItem

@Dao
interface WishListDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WishListItem)

    @Delete
    suspend fun delete(item: WishListItem)

    @Transaction
    @Query("SELECT * FROM wish_list_items")
    fun getWishList(): LiveData<List<WishListItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE item_category IN (:categoryIds)")
    fun getFilteredWishList(categoryIds: Array<Long>): LiveData<List<WishListItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE id = (:itemId)")
    fun getWishListItem(itemId: Int): LiveData<WishListItemWithCategory>
}