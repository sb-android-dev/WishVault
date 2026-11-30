package com.sbdev.project.wishvault.di

import android.content.Context
import androidx.room.Room
import com.sbdev.project.wishvault.BuildConfig
import com.sbdev.project.wishvault.data.backup.FileBackupRepository
import com.sbdev.project.wishvault.data.linkresolve.ShortLinkResolver
import com.sbdev.project.wishvault.data.linkresolve.WorkManagerLinkResolutionScheduler
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import com.sbdev.project.wishvault.domain.url.LinkResolver
import com.sbdev.project.wishvault.data.local.SeedCallback
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.preferences.DataStoreSettingsRepository
import com.sbdev.project.wishvault.data.notifications.AndroidNotificationPermission
import com.sbdev.project.wishvault.data.notifications.DataStorePromptMemoryStore
import com.sbdev.project.wishvault.data.notifications.NotificationPermission
import com.sbdev.project.wishvault.data.notifications.PromptMemoryStore
import com.sbdev.project.wishvault.data.repository.Clock
import com.sbdev.project.wishvault.data.repository.RoomCategoryRepository
import com.sbdev.project.wishvault.data.repository.RoomWishItemRepository
import com.sbdev.project.wishvault.data.repository.RoomWishlistRepository
import com.sbdev.project.wishvault.domain.repository.BackupRepository
import com.sbdev.project.wishvault.domain.repository.CategoryRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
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
    @Binds abstract fun bindNotificationPermission(impl: AndroidNotificationPermission): NotificationPermission
    @Binds abstract fun bindPromptMemoryStore(impl: DataStorePromptMemoryStore): PromptMemoryStore
}
