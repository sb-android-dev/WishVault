package com.sbdev.project.wishvault.data.pricecheck

import com.sbdev.project.wishvault.data.push.BackInStockAlert
import com.sbdev.project.wishvault.data.push.BackInStockNotifier
import com.sbdev.project.wishvault.data.linkpreview.PageFetch
import com.sbdev.project.wishvault.product.page.Availability
import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sbdev.project.wishvault.data.linkpreview.ProductPageFetcher
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.push.PriceDropAlert
import com.sbdev.project.wishvault.data.push.PriceDropNotifier
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.PriceRemote
import com.sbdev.project.wishvault.data.sync.SyncScheduler
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.domain.pricecheck.DailyCheckTime
import com.sbdev.project.wishvault.domain.pricecheck.LastPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.ManualPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.PageRead
import com.sbdev.project.wishvault.domain.pricecheck.PriceCheckRunner
import com.sbdev.project.wishvault.domain.pricecheck.PriceReporter
import com.sbdev.project.wishvault.domain.pricecheck.ProductPriceSource
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.product.price.PagePrice
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

internal val Context.priceCheckStore: DataStore<Preferences> by preferencesDataStore(name = "price_check")
private val DAILY_MINUTE = intPreferencesKey("daily_minute")

/**
 * Price checks run on the phone: shops refuse the server, not phones. Once a day, at this
 * phone's own minute between 07:00 and 10:00 local time ([DailyCheckTime]), on a network
 * connection and not on low battery; plus "Check prices" ([checkNow]).
 *
 * Each daily run schedules the next one, so the time stays in the morning slot however late
 * Android let the last one run.
 */
@Singleton
class PriceCheckScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
) {
    private val workManager get() = WorkManager.getInstance(context)

    /**
     * Call from `Application.onCreate`: the daily check runs only while someone is signed in.
     * Signed out, the phone holds no wishlist (signing out clears it), so there is nothing to check.
     */
    fun start(scope: CoroutineScope) {
        scope.launch {
            workManager.cancelUniqueWork(OLD_PERIODIC_WORK) // the 12-hourly check of earlier versions
            auth.currentUser.map { it?.uid }.distinctUntilChanged().collect { uid ->
                if (uid != null) {
                    workManager.enqueueUniqueWork(DAILY_WORK, ExistingWorkPolicy.KEEP, dailyRequest())
                } else {
                    workManager.cancelUniqueWork(DAILY_WORK)
                    workManager.cancelUniqueWork(ONE_OFF_WORK)
                }
            }
        }
    }

    /** From the daily run itself: the next one, after this one finishes (none once signed out). */
    suspend fun scheduleNextDaily() {
        if (auth.currentUser.value == null) return
        workManager.enqueueUniqueWork(DAILY_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, dailyRequest())
    }

    /**
     * Checks every item with a link now: "Check prices" (rationed by AppManualPriceCheck), or with
     * [developer] the debug tool, which skips the ration and so isn't shown or reported as a check.
     */
    fun checkNow(developer: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<PriceCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(PriceCheckWorker.KEY_FORCE to true, PriceCheckWorker.KEY_DEVELOPER to developer))
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(ONE_OFF_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    private suspend fun dailyRequest() = OneTimeWorkRequestBuilder<PriceCheckWorker>()
        .setInitialDelay(
            DailyCheckTime.delayUntilNext(System.currentTimeMillis(), TimeZone.getDefault(), dailyMinute()),
            TimeUnit.MILLISECONDS,
        )
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
        )
        .setInputData(workDataOf(PriceCheckWorker.KEY_DAILY to true))
        .addTag(TAG)
        .build()

    /** This install's minute of the day for the check, picked once. */
    private suspend fun dailyMinute(): Int {
        context.priceCheckStore.data.first()[DAILY_MINUTE]?.let { return it }
        val minute = DailyCheckTime.pickMinute()
        context.priceCheckStore.edit { it[DAILY_MINUTE] = minute }
        return minute
    }

    private companion object {
        const val TAG = "price_check"
        const val DAILY_WORK = "price_check_daily"
        const val OLD_PERIODIC_WORK = "price_check_periodic"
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
    private val backInStock: BackInStockNotifier,
    private val reporter: PriceReporter,
    private val prices: PriceRemote,
    private val db: WishlistDatabase,
    private val sync: SyncScheduler,
    private val scheduler: PriceCheckScheduler,
    private val priceChecks: ManualPriceCheck,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        try {
            check()
        } finally {
            if (inputData.getBoolean(KEY_DAILY, false)) scheduler.scheduleNextDaily()
        }
        return Result.success()
    }

    private suspend fun check() {
        if (auth.currentUser.value == null) {
            Log.i(TAG, "Price check skipped: signed out")
            return
        }
        val source = ProductPriceSource { url ->
            when (val page = fetcher.fetchPage(url)) {
                PageFetch.Gone -> PageRead.Gone
                PageFetch.Blocked, PageFetch.Failed -> PageRead.Failed
                is PageFetch.Page -> {
                    val price = page.preview.price
                    when {
                        page.preview.availability == Availability.OUT_OF_STOCK -> PageRead.OutOfStock
                        price == null -> PageRead.NoPrice
                        else -> PageRead.Found(PagePrice(price, page.preview.currency))
                    }
                }
            }
        }
        val force = inputData.getBoolean(KEY_FORCE, false)
        val appCurrency = settings.settings.first().currencyCode
        val notifyDrop: suspend (WishItem, Double) -> Unit = { item, newPrice ->
            notifier.show(PriceDropAlert(item.id, item.name, item.imageUrl, item.price, newPrice, item.currency ?: appCurrency))
        }
        val notifyBackInStock: suspend (WishItem) -> Unit = { item ->
            // [item] is from before the check; the price it found, if any, is saved by now.
            val now = items.getItem(item.id) ?: item
            backInStock.show(BackInStockAlert(item.id, item.name, item.imageUrl, now.price.takeIf { it > 0 }, item.currency ?: appCurrency))
        }
        val summary = PriceCheckRunner(
            items, source, now = System::currentTimeMillis, onDrop = notifyDrop, reporter = reporter, onBackInStock = notifyBackInStock,
        )
            .run(appCurrency = appCurrency, force = force, dueIds = if (force) null else serverDue())
        Log.i(TAG, "Price check: $summary")
        summary.storesWithoutPrices.forEach { store ->
            Log.w(TAG, "$store: pages load but show no price; the shop may have changed its pages")
        }
        if (summary.checked > 0) {
            // Upload what was read, so the server can share it.
            sync.syncNow(ExistingWorkPolicy.APPEND_OR_REPLACE)
            // Shown under "Check prices" on the account's phones. A run that found nothing due
            // (another phone read it all) isn't a check: that phone's stands. Nor is the debug
            // tool's: it didn't take the "Check prices" slot, so "Manual" would mislead.
            if (!inputData.getBoolean(KEY_DEVELOPER, false)) {
                priceChecks.checkFinished(LastPriceCheck(System.currentTimeMillis(), manual = force))
            }
        }
    }

    /** The items the server says no phone has read lately; null (check by local times) if it can't be asked. */
    private suspend fun serverDue(): Set<Long>? = when (val result = prices.dueItems()) {
        is ApiResult.Success -> result.value.itemIds.chunked(500).flatMap { db.itemDao.getIdsByUuids(it) }.toSet()
        is ApiResult.Failure -> null.also { Log.w(TAG, "Couldn't get the due list: ${result.error}") }
    }

    companion object {
        const val KEY_FORCE = "force"
        const val KEY_DEVELOPER = "developer"
        const val KEY_DAILY = "daily"
        private const val TAG = "PriceCheckWorker"
    }
}
