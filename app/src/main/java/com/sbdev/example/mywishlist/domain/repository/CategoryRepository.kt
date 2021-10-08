package com.sbdev.example.mywishlist.domain.repository

import com.sbdev.example.mywishlist.domain.model.CategoryItem
import kotlinx.coroutines.flow.Flow

interface CategoryRepository {

    suspend fun insert(item: CategoryItem)

    suspend fun insertAll(items: List<CategoryItem>)

    suspend fun delete(item: CategoryItem)

    fun getCategoryList(): Flow<List<CategoryItem>>

}