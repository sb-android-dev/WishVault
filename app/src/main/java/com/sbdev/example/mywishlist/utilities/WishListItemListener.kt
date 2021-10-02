package com.sbdev.example.mywishlist.utilities

import com.sbdev.example.mywishlist.data.db.entities.WishListItem

interface WishListItemListener {

    fun onClick(item: WishListItem)
    fun onRemove(item: WishListItem)

}