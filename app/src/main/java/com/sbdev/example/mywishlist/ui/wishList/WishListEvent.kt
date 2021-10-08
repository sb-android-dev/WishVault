package com.sbdev.example.mywishlist.ui.wishList

import com.sbdev.example.mywishlist.domain.model.WishListItem

sealed class WishListEvent {
    data class DeleteWishItem(val item: WishListItem): WishListEvent()
    object RestoreItem: WishListEvent()
}