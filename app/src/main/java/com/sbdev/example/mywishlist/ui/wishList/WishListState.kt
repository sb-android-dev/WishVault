package com.sbdev.example.mywishlist.ui.wishList

import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory

data class WishListState(
    val items: List<WishListItemWithCategory> = emptyList()
)
