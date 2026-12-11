package com.sbdev.project.wishvault.di

import com.sbdev.project.wishvault.data.push.BackInStockNotifier
import com.sbdev.project.wishvault.BuildConfig
import com.sbdev.project.wishvault.data.push.AndroidPriceDropNotifier
import com.sbdev.project.wishvault.data.push.BuildDeviceModel
import com.sbdev.project.wishvault.data.push.PriceDropNotifier
import com.sbdev.project.wishvault.data.push.DataStorePushTokenStore
import com.sbdev.project.wishvault.data.push.DeviceModel
import com.sbdev.project.wishvault.data.push.DeviceRemote
import com.sbdev.project.wishvault.data.push.FirebasePushTokens
import com.sbdev.project.wishvault.data.push.PushTokenSource
import com.sbdev.project.wishvault.data.push.PushTokenStore
import com.sbdev.project.wishvault.data.remote.FirebaseAuthInterceptor
import com.sbdev.project.wishvault.data.remote.FirebaseIdTokenSource
import com.sbdev.project.wishvault.data.remote.IdTokenSource
import com.sbdev.project.wishvault.data.remote.AccountRemote
import com.sbdev.project.wishvault.data.sync.AccountDeletedSignal
import com.sbdev.project.wishvault.data.remote.PriceRemote
import com.sbdev.project.wishvault.data.remote.SyncRemote
import com.sbdev.project.wishvault.data.pricecheck.AppManualPriceCheck
import com.sbdev.project.wishvault.data.pricecheck.QueuedPriceReporter
import com.sbdev.project.wishvault.domain.pricecheck.ManualPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.PriceReporter
import com.sbdev.project.wishvault.data.sync.AppLocalDataReset
import com.sbdev.project.wishvault.data.sync.LocalDataReset
import com.sbdev.project.wishvault.data.remote.TokenRefreshAuthenticator
import com.sbdev.project.wishvault.data.remote.WishVaultApi
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * Its own client (not shared with link previews): it carries the auth interceptor. Timeouts
     * allow for the free Render instance waking from sleep, which takes up to about a minute.
     */
    @Provides
    @Singleton
    fun provideWishVaultApi(
        authInterceptor: FirebaseAuthInterceptor,
        authenticator: TokenRefreshAuthenticator,
        accountDeleted: AccountDeletedSignal,
    ): WishVaultApi {
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(75, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "WishVault/${BuildConfig.VERSION_NAME} (Android)")
                        .build()
                )
            }
            .addInterceptor(authInterceptor)
            .authenticator(authenticator)
            .build()
        return WishVaultApi(client, BuildConfig.API_BASE_URL, onAccountDeleted = accountDeleted::raise)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkBindingsModule {
    @Binds abstract fun bindIdTokenSource(impl: FirebaseIdTokenSource): IdTokenSource
    @Binds abstract fun bindSyncRemote(impl: WishVaultApi): SyncRemote
    @Binds abstract fun bindPriceRemote(impl: WishVaultApi): PriceRemote
    @Binds abstract fun bindAccountRemote(impl: WishVaultApi): AccountRemote
    @Binds abstract fun bindPriceReporter(impl: QueuedPriceReporter): PriceReporter
    @Binds abstract fun bindManualPriceCheck(impl: AppManualPriceCheck): ManualPriceCheck
    @Binds abstract fun bindLocalDataReset(impl: AppLocalDataReset): LocalDataReset
    @Binds abstract fun bindDeviceRemote(impl: WishVaultApi): DeviceRemote
    @Binds abstract fun bindPushTokenSource(impl: FirebasePushTokens): PushTokenSource
    @Binds abstract fun bindPushTokenStore(impl: DataStorePushTokenStore): PushTokenStore
    @Binds abstract fun bindDeviceModel(impl: BuildDeviceModel): DeviceModel
    @Binds abstract fun bindPriceDropNotifier(impl: AndroidPriceDropNotifier): PriceDropNotifier
    @Binds abstract fun bindBackInStockNotifier(impl: AndroidPriceDropNotifier): BackInStockNotifier
}
