package com.sbdev.example.mywishlist.domain.model

import androidx.room.Embedded
import androidx.room.Relation
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.model.WishListItem

data class WishListItemWithCategory(

    @Embedded
    val wishListItem: WishListItem,

    @Relation(entity = CategoryItem::class, entityColumn = "id", parentColumn = "item_category")
    val categoryItem: CategoryItem

)