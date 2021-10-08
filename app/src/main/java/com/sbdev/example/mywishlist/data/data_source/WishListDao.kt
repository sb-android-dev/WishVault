package com.sbdev.example.mywishlist.data.data_source

import androidx.lifecycle.LiveData
import androidx.room.*
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import kotlinx.coroutines.flow.Flow

@Dao
interface WishListDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WishListItem)

    @Delete
    suspend fun delete(item: WishListItem)

    @Transaction
    @Query("SELECT * FROM wish_list_items")
    fun getWishList(): Flow<List<WishListItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE item_category IN (:categoryIds)")
    fun getFilteredWishList(categoryIds: Array<Long>): Flow<List<WishListItemWithCategory>>

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE id = :itemId")
    suspend fun getWishListItem(itemId: Int): WishListItemWithCategory

    @Transaction
    @Query("SELECT * FROM wish_list_items WHERE item_name LIKE '%' || :searchTerm || '%'")
    fun getSearchedWishList(searchTerm: String): Flow<List<WishListItemWithCategory>>
}