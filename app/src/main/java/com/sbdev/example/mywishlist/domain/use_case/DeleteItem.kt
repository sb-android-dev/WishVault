package com.sbdev.example.mywishlist.domain.use_case

import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.repository.WishListRepository

class DeleteItem(
    private val repository: WishListRepository
) {

    suspend operator fun invoke(item: WishListItem){
        repository.deleteItem(item)
    }

}