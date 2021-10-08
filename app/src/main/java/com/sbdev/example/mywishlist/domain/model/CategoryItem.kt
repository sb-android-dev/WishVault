package com.sbdev.example.mywishlist.domain.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey

@Entity(tableName = "category_items")
data class CategoryItem(
    @ColumnInfo(name = "item_name")
    var name: String,

    @ColumnInfo(name = "item_color")
    var color: Int,

    @ColumnInfo(name = "item_background")
    var background: Int
){
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null

    @Ignore
    var isSelected:Boolean = false
}