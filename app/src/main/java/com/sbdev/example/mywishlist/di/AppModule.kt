package com.sbdev.example.mywishlist.di

import android.content.Context
import androidx.room.Room
import com.sbdev.example.mywishlist.BuildConfig
import com.sbdev.example.mywishlist.data.backup.FileBackupRepository
import com.sbdev.example.mywishlist.data.linkresolve.ShortLinkResolver
import com.sbdev.example.mywishlist.data.linkresolve.WorkManagerLinkResolutionScheduler
import com.sbdev.example.mywishlist.domain.url.LinkResolutionScheduler
import com.sbdev.example.mywishlist.domain.url.LinkResolver
import com.sbdev.example.mywishlist.data.local.SeedCallback
import com.sbdev.example.mywishlist.data.local.WishlistDatabase
import com.sbdev.example.mywishlist.data.preferences.DataStoreSettingsRepository
import com.sbdev.example.mywishlist.data.repository.Clock
import com.sbdev.example.mywishlist.data.repository.RoomCategoryRepository
import com.sbdev.example.mywishlist.data.repository.RoomWishItemRepository
import com.sbdev.example.mywishlist.data.repository.RoomWishlistRepository
import com.sbdev.example.mywishlist.domain.repository.BackupRepository
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.repository.WishlistRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): WishlistDatabase =
        Room.databaseBuilder(context, WishlistDatabase::class.java, WishlistDatabase.DATABASE_NAME)
            .addCallback(SeedCallback)
            .addMigrations(*WishlistDatabase.ALL_MIGRATIONS)
            .build()

    @Provides
    fun provideClock(): Clock = Clock { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun provideLinkResolver(): LinkResolver =
        ShortLinkResolver(ShortLinkResolver.defaultClient(), userAgent = "WishVault/${BuildConfig.VERSION_NAME} (Android)")

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun bindItems(impl: RoomWishItemRepository): WishItemRepository
    @Binds abstract fun bindCategories(impl: RoomCategoryRepository): CategoryRepository
    @Binds abstract fun bindLists(impl: RoomWishlistRepository): WishlistRepository
    @Binds abstract fun bindSettings(impl: DataStoreSettingsRepository): SettingsRepository
    @Binds abstract fun bindBackup(impl: FileBackupRepository): BackupRepository
    @Binds abstract fun bindLinkResolutionScheduler(impl: WorkManagerLinkResolutionScheduler): LinkResolutionScheduler
}
