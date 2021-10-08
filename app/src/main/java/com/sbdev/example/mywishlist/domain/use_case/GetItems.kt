package com.sbdev.example.mywishlist.domain.use_case

import android.location.Criteria
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.domain.repository.WishListRepository
import com.sbdev.example.mywishlist.domain.util.WishListFilter
import kotlinx.coroutines.flow.Flow

class GetItems(
    private val repository: WishListRepository
) {

    operator fun invoke(filterCriteria: WishListFilter): Flow<List<WishListItemWithCategory>> {
        return when {
            filterCriteria.searchText.isNotEmpty() -> repository.getSearchedWishList(filterCriteria.searchText)
            filterCriteria.categoryIds.isNotEmpty() -> repository.getFilteredWishList(filterCriteria.categoryIds)
            else -> repository.getWishList()
        }
    }

}