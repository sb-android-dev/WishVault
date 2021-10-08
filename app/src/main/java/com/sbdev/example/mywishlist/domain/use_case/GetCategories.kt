package com.sbdev.example.mywishlist.domain.use_case

import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import kotlinx.coroutines.flow.Flow

class GetCategories(
    private val repository: CategoryRepository
) {

    operator fun invoke(): Flow<List<CategoryItem>> {
        return repository.getCategoryList()
    }

}