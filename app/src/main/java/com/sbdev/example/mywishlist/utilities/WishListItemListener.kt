package com.sbdev.example.mywishlist.utilities

import com.sbdev.example.mywishlist.domain.model.WishListItem

interface WishListItemListener {

    fun onClick(item: WishListItem)
    fun onRemove(item: WishListItem)

}