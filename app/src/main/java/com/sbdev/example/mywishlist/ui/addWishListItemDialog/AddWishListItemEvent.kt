package com.sbdev.example.mywishlist.ui.addWishListItemDialog

import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.ui.wishList.WishListEvent

sealed class AddWishListItemEvent {
    data class AddWishListItem(val item: WishListItem): AddWishListItemEvent()
    data class DeleteWishListItem(val item: WishListItem): AddWishListItemEvent()
    object RestoreItem: AddWishListItemEvent()
}