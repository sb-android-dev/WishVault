package com.sbdev.example.mywishlist.ui.wishList

import com.sbdev.example.mywishlist.data.db.entities.WishListItem

interface AddDialogListener {

    fun onAddButtonClicked(item: WishListItem)

}