package com.sbdev.example.mywishlist.data.db

import androidx.room.Embedded
import androidx.room.Relation
import com.sbdev.example.mywishlist.data.db.entities.CategoryItem
import com.sbdev.example.mywishlist.data.db.entities.WishListItem

data class WishListItemWithCategory(

    @Embedded
    val wishListItem: WishListItem,

    @Relation(entity = CategoryItem::class, entityColumn = "id", parentColumn = "item_category")
    val categoryItem: CategoryItem

)