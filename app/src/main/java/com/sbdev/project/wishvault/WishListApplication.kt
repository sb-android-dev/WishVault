package com.sbdev.project.wishvault

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.sbdev.project.wishvault.data.pricecheck.PriceCheckScheduler
import com.sbdev.project.wishvault.data.push.PushScheduler
import com.sbdev.project.wishvault.data.sync.AccountDeletionWatcher
import com.sbdev.project.wishvault.data.sync.SyncScheduler
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import com.sbdev.project.wishvault.reminders.Notifications
import com.sbdev.project.wishvault.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

@HiltAndroidApp
class WishListApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var widgetUpdater: WidgetUpdater
    @Inject lateinit var linkResolution: LinkResolutionScheduler
    @Inject lateinit var priceCheck: PriceCheckScheduler
    @Inject lateinit var sync: SyncScheduler
    @Inject lateinit var push: PushScheduler
    @Inject lateinit var accountDeletion: AccountDeletionWatcher
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        widgetUpdater.start()
        // Resolve short links saved offline, restored from backup, or migrated from older versions.
        linkResolution.schedulePending()
        priceCheck.start(appScope)
        sync.start()
        push.start()
        accountDeletion.start()
    }

    /**
     * Product images are hot-linked from shop/CDN pages. Some hosts (e.g. Wikimedia) reject
     * generic HTTP-library user agents, so identify the app explicitly.
     *
     * Downloaded images are kept in a disk cache so the vault shows photos offline and doesn't
     * re-download them on every launch; decoded bitmaps stay in memory while scrolling.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "WishVault/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                )
            }
            .build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    private companion object {
        const val IMAGE_DISK_CACHE_BYTES = 100L * 1024 * 1024
    }
}
