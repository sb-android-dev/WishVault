package com.sbdev.example.mywishlist.domain.use_case

import com.sbdev.example.mywishlist.domain.model.InvalidWishListItemException
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.repository.WishListRepository

class AddItem(
    private val repository: WishListRepository
) {

    suspend operator fun invoke(item: WishListItem){
        repository.upsertItem(item)
    }

}