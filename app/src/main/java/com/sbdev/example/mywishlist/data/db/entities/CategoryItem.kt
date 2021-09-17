package com.sbdev.example.mywishlist.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey

@Entity(tableName = "category_items")
data class CategoryItem(
    @ColumnInfo(name = "item_name")
    var name: String
){
    @PrimaryKey(autoGenerate = true)
    var id: Long? = null

    @Ignore
    var isSelected:Boolean = false
}