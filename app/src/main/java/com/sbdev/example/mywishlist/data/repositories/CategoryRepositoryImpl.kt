package com.sbdev.example.mywishlist.data.repositories

import com.sbdev.example.mywishlist.data.data_source.CategoryListDao
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import kotlinx.coroutines.flow.Flow

class CategoryRepositoryImpl(
    private val dao: CategoryListDao
): CategoryRepository {

    override suspend fun insert(item: CategoryItem) {
        dao.insert(item)
    }

    override suspend fun insertAll(items: List<CategoryItem>) {
        dao.insertAll(items)
    }

    override suspend fun delete(item: CategoryItem) {
        dao.delete(item)
    }

    override fun getCategoryList(): Flow<List<CategoryItem>> {
        return dao.getCategoryList()
    }
}