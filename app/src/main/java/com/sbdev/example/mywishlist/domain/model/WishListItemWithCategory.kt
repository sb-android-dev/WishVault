package com.sbdev.example.mywishlist.domain.model

import androidx.room.Embedded
import androidx.room.Relation

data class WishListItemWithCategory(

    @Embedded
    val wishListItem: WishListItem,

    @Relation(entity = CategoryItem::class, entityColumn = "id", parentColumn = "item_category")
    val categoryItem: CategoryItem

)