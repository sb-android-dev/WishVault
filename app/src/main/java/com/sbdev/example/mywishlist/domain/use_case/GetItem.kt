package com.sbdev.example.mywishlist.domain.use_case

import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.domain.repository.WishListRepository

class GetItem(
    private val repository: WishListRepository
) {

    suspend operator fun invoke(id: Int): WishListItemWithCategory?{
        return repository.getWishListItem(id)
    }

}