package com.sbdev.project.wishvault.data.pricecheck

import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.product.price.PagePrice
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sbdev.project.wishvault.data.linkpreview.ProductPageFetcher
import com.sbdev.project.wishvault.data.push.PriceDropAlert
import com.sbdev.project.wishvault.data.push.PriceDropNotifier
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.pricecheck.PriceCheckRunner
import com.sbdev.project.wishvault.domain.pricecheck.ProductPriceSource
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Price checking on the phone with the Tier 1 extractor. Signed out, it checks every tracked
 * item. Signed in, the server checks prices and pushes drops, so the phone only checks the items
 * the server reports it can't read (`server_check_blocked`, e.g. a shop's bot check); a price it
 * finds is saved as an edit, so sync uploads it and the server's history stays complete.
 */
@Singleton
class PriceCheckScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val workManager get() = WorkManager.getInstance(context)

    /** Every 12 hours on a network connection, not on low battery. */
    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<PriceCheckWorker>(12, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .addTag(TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Checks every eligible item now, ignoring when it was last checked (debug tool). */
    fun checkNow() {
        val request = OneTimeWorkRequestBuilder<PriceCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(PriceCheckWorker.KEY_FORCE to true))
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(ONE_OFF_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val TAG = "price_check"
        const val PERIODIC_WORK = "price_check_periodic"
        const val ONE_OFF_WORK = "price_check_now"
    }
}

@HiltWorker
class PriceCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val items: WishItemRepository,
    private val fetcher: ProductPageFetcher,
    private val settings: SettingsRepository,
    private val auth: AuthRepository,
    private val notifier: PriceDropNotifier,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val source = ProductPriceSource { url ->
            fetcher.fetch(url)?.let { preview -> preview.price?.let { PagePrice(it, preview.currency) } }
        }
        val force = inputData.getBoolean(KEY_FORCE, false)
        val appCurrency = settings.settings.first().currencyCode
        // A drop found here gets the same notification as a pushed one: for items the server
        // can't check, this is the only place their drops are found.
        val notifyDrop: suspend (WishItem, Double) -> Unit = { item, newPrice ->
            notifier.show(PriceDropAlert(item.id, item.name, item.imageUrl, item.price, newPrice, item.currency ?: appCurrency))
        }
        PriceCheckRunner(items, source, now = System::currentTimeMillis, onDrop = notifyDrop).run(
            appCurrency = appCurrency,
            force = force,
            // "Check now" (debug) still checks everything.
            onlyServerBlocked = auth.currentUser.value != null && !force,
        )
        return Result.success()
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}
