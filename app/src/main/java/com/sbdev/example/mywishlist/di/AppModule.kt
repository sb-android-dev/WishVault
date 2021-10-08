package com.sbdev.example.mywishlist.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sbdev.example.mywishlist.data.data_source.CategoryListDao
import com.sbdev.example.mywishlist.data.data_source.WishListDatabase
import com.sbdev.example.mywishlist.data.repositories.CategoryRepositoryImpl
import com.sbdev.example.mywishlist.data.repositories.WishListRepositoryImpl
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import com.sbdev.example.mywishlist.domain.repository.WishListRepository
import com.sbdev.example.mywishlist.domain.use_case.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Provider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideWishListDatabase(@ApplicationContext context: Context, daoProvider: Provider<CategoryListDao>): WishListDatabase{
        return Room.databaseBuilder(
            context,
            WishListDatabase::class.java,
            WishListDatabase.DATABASE_NAME
        ).addCallback(object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)

                CoroutineScope(Dispatchers.IO).launch {
                    daoProvider.get().insertAll(WishListDatabase.populateCategories())
                }
            }
        })
            .addMigrations(WishListDatabase.MIGRATION_1_2)
            .addMigrations(WishListDatabase.MIGRATION_2_3)
            .addMigrations(WishListDatabase.MIGRATION_3_4)
            .addMigrations(WishListDatabase.MIGRATION_4_5)
            .build()
    }

    @Provides
    fun provideCategoryDao(db: WishListDatabase): CategoryListDao{
        return db.categoryListDao
    }

    @Provides
    @Singleton
    fun provideWishListRepository(db: WishListDatabase): WishListRepository{
        return WishListRepositoryImpl(db.wishListDao)
    }

    @Provides
    @Singleton
    fun provideCategoryRepository(db: WishListDatabase): CategoryRepository{
        return CategoryRepositoryImpl(db.categoryListDao)
    }

    @Provides
    @Singleton
    fun provideWishListUseCases(repository: WishListRepository): WishListUseCases{
        return WishListUseCases(
            getItems = GetItems(repository),
            getItem = GetItem(repository),
            addItem = AddItem(repository),
            deleteItem = DeleteItem(repository)
        )
    }

    @Provides
    @Singleton
    fun provideCategoryUseCase(repository: CategoryRepository): CategoryUseCase{
        return CategoryUseCase(
            getCategories = GetCategories(repository)
        )
    }

}