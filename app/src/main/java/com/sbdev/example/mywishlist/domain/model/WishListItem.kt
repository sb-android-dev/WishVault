package com.sbdev.example.mywishlist.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.lang.Exception

@Entity(tableName = "wish_list_items")
data class WishListItem(
    @ColumnInfo(name = "item_name")
    var name: String,

    @ColumnInfo(name = "item_price")
    var price: Double,

    @ColumnInfo(name = "item_category")
    var categoryId: Long,

    @ColumnInfo(name = "item_note")
    var note: String = "",

    @ColumnInfo(name = "item_link")
    var link: String = ""
){
    @PrimaryKey(autoGenerate = true)
    var id: Int? = null
}

class InvalidWishListItemException(message: String): Exception(message)
