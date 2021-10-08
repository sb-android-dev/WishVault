package com.sbdev.example.mywishlist.data.data_source

import androidx.lifecycle.LiveData
import androidx.room.*
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryListDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: CategoryItem)

    @Insert
    suspend fun insertAll(items: List<CategoryItem>)

    @Delete
    suspend fun delete(item: CategoryItem)

    @Query("SELECT * FROM category_items")
    fun getCategoryList(): Flow<List<CategoryItem>>

}