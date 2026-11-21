package com.sbdev.example.mywishlist.data.pricecheck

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
import com.sbdev.example.mywishlist.data.linkpreview.LinkPreviewFetcher
import com.sbdev.example.mywishlist.domain.pricecheck.PagePrice
import com.sbdev.example.mywishlist.domain.pricecheck.PriceCheckRunner
import com.sbdev.example.mywishlist.domain.pricecheck.ProductPriceSource
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local price checking (Phase 2): re-reads product pages with the Tier 1 extractor so price-drop
 * alerts work before the backend checker (Phase 4) exists.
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
    private val fetcher: LinkPreviewFetcher,
    private val settings: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val source = ProductPriceSource { url ->
            fetcher.fetch(url)?.let { preview -> preview.price?.let { PagePrice(it, preview.currency) } }
        }
        PriceCheckRunner(items, source, now = System::currentTimeMillis)
            .run(appCurrency = settings.settings.first().currencyCode, force = inputData.getBoolean(KEY_FORCE, false))
        return Result.success()
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}
