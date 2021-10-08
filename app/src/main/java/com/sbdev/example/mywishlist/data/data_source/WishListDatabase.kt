package com.sbdev.example.mywishlist.data.data_source

import android.graphics.Color
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.model.WishListItem

@Database(
    entities = [WishListItem::class, CategoryItem::class],
    version = 5
)
abstract class WishListDatabase : RoomDatabase() {

    abstract val wishListDao: WishListDao
    abstract val categoryListDao: CategoryListDao

    companion object {
        const val DATABASE_NAME = "wish_list_db.db"

        /*
        Version 2
        adds nothing
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
            }
        }

        /*
        Version 3
        adds "item_note" column to "wish_list_items"
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_note TEXT NOT NULL DEFAULT ''")
            }
        }

        /*
        Version 4
        adds "item_link" column to "wish_list_items"
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_link TEXT NOT NULL DEFAULT ''")
            }
        }

        /*
        Version 5
        adds "item_color" column to "category_items"
        adds "item_background" column to "category_items"
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE category_items ADD COLUMN item_color INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE category_items ADD COLUMN item_background INTEGER NOT NULL DEFAULT 0")

                val categories = populateCategories()
                for(i in categories.indices){
                    database.execSQL("UPDATE category_items SET item_color=${categories[i].color}, item_background=${categories[i].background} " +
                            "WHERE id = ${i+1}")
                }
            }
        }

        /*
        Version 6
        remove old entries from "category_items"
        adds new entries to "category_items"
         */
//        private val MIGRATION_5_6 = object : Migration(5, 6) {
//            override fun migrate(database: SupportSQLiteDatabase) {
//                database.execSQL("DELETE FROM category_items")
//                database.execSQL("DELETE FROM sqlite_sequence WHERE NAME = 'category_items'")
//                val categories = populateCategories()
//                for(i in categories.indices){
//                    database.execSQL("INSERT INTO category_items (id, item_name, item_color, item_background) " +
//                            "VALUES (0, '${categories[i].name}', ${categories[i].color}, ${categories[i].background})")
//                }
//            }
//        }

        fun populateCategories(): List<CategoryItem> {
            val categories: MutableList<CategoryItem> = mutableListOf()
//            categories.add(CategoryItem("grocery"))
//            categories.add(CategoryItem("mobile"))
//            categories.add(CategoryItem("fashion"))
//            categories.add(CategoryItem("beauty"))
//            categories.add(CategoryItem("electronics"))
//            categories.add(CategoryItem("appliances"))
//            categories.add(CategoryItem("home"))
//            categories.add(CategoryItem("sports"))
//            categories.add(CategoryItem("toys"))

            categories.add(CategoryItem("grocery", Color.parseColor("#f288ab"), Color.parseColor("#e9dde1")))
            categories.add(CategoryItem("mobile", Color.parseColor("#ad88f2"), Color.parseColor("#e1dde9")))
            categories.add(CategoryItem("fashion", Color.parseColor("#88c2f2"), Color.parseColor("#dde4e9")))
            categories.add(CategoryItem("beauty", Color.parseColor("#88e5f2"), Color.parseColor("#dde7e9")))
            categories.add(CategoryItem("electronics", Color.parseColor("#88f28b"), Color.parseColor("#dde9dd")))
            categories.add(CategoryItem("appliances", Color.parseColor("#e7f288"), Color.parseColor("#e8e9dd")))
            categories.add(CategoryItem("home", Color.parseColor("#f2d788"), Color.parseColor("#e9e6dd")))
            categories.add(CategoryItem("sports", Color.parseColor("#f2a088"), Color.parseColor("#e9e0dd")))
            categories.add(CategoryItem("toys", Color.parseColor("#f28888"), Color.parseColor("#e9dddd")))

            return categories
        }
    }

}