package com.sbdev.example.mywishlist

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.sbdev.example.mywishlist.data.pricecheck.PriceCheckScheduler
import com.sbdev.example.mywishlist.domain.url.LinkResolutionScheduler
import com.sbdev.example.mywishlist.reminders.Notifications
import com.sbdev.example.mywishlist.widget.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class WishListApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var widgetUpdater: WidgetUpdater
    @Inject lateinit var linkResolution: LinkResolutionScheduler
    @Inject lateinit var priceCheck: PriceCheckScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        widgetUpdater.start()
        // Resolve short links saved offline, restored from backup, or migrated from older versions.
        linkResolution.schedulePending()
        priceCheck.schedulePeriodic()
    }

    /**
     * Product images are hot-linked from shop/CDN pages. Some hosts (e.g. Wikimedia) reject
     * generic HTTP-library user agents, so identify the app explicitly.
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
            .crossfade(true)
            .build()
    }
}
