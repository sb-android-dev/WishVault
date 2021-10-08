package com.sbdev.example.mywishlist.ui.wishList

import com.sbdev.example.mywishlist.domain.model.WishListItem

interface AddDialogListener {

    fun onAddButtonClicked(item: WishListItem)

}