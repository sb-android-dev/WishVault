package com.sbdev.example.mywishlist.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sbdev.example.mywishlist.data.db.entities.CategoryItem
import com.sbdev.example.mywishlist.data.db.entities.WishListItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [WishListItem::class, CategoryItem::class],
    version = 4
)
abstract class WishListDatabase : RoomDatabase() {

    abstract fun getWishListDao(): WishListDao
    abstract fun getCategoryListDao(): CategoryListDao

    companion object {
        @Volatile
        private var instance: WishListDatabase? = null
        private val LOCK = Any()

        operator fun invoke(context: Context) = instance ?: synchronized(LOCK) {
            instance ?: createDatabase(context).also { instance = it }
        }

        private fun createDatabase(context: Context) = Room.databaseBuilder(
            context.applicationContext,
            WishListDatabase::class.java,
            "wish_list_db.db"
        ).addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)

                if (instance != null) {
                    val dao = instance!!.getCategoryListDao()
                    CoroutineScope(Dispatchers.Main).launch {
                        dao.insertAll(populateCategories())
                    }
                }

            }
        })
            .addMigrations(MIGRATION_1_2)
            .addMigrations(MIGRATION_2_3)
            .addMigrations(MIGRATION_3_4)
            .build()

        /*
        Version 2
        adds nothing
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
            }
        }

        /*
        Version 3
        adds "item_note" column to "wish_list_items"
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_note TEXT NOT NULL DEFAULT ''")
            }
        }

        /*
        Version 4
        adds "item_link" column to "wish_list_items"
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE wish_list_items ADD COLUMN item_link TEXT NOT NULL DEFAULT ''")
            }
        }

        fun populateCategories(): List<CategoryItem> {
            val categories: MutableList<CategoryItem> = mutableListOf()
            categories.add(CategoryItem("grocery"))
            categories.add(CategoryItem("mobile"))
            categories.add(CategoryItem("fashion"))
            categories.add(CategoryItem("beauty"))
            categories.add(CategoryItem("electronics"))
            categories.add(CategoryItem("appliances"))
            categories.add(CategoryItem("home"))
            categories.add(CategoryItem("sports"))
            categories.add(CategoryItem("toys"))

            return categories
        }
    }

}