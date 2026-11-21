package com.sbdev.example.mywishlist.data.linkresolve

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.domain.url.LinkResolutionScheduler
import com.sbdev.example.mywishlist.domain.url.LinkResolver
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Short-link resolution runs as network-constrained WorkManager jobs, one unique job per item. */
@Singleton
class WorkManagerLinkResolutionScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : LinkResolutionScheduler {

    private val workManager get() = WorkManager.getInstance(context)

    private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    override fun schedule(itemId: Long) {
        val request = OneTimeWorkRequestBuilder<LinkResolutionWorker>()
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(LinkResolutionWorker.KEY_ITEM_ID to itemId))
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork("resolve_link_$itemId", ExistingWorkPolicy.REPLACE, request)
    }

    override fun schedulePending() {
        val request = OneTimeWorkRequestBuilder<PendingLinksSweepWorker>().addTag(TAG).build()
        workManager.enqueueUniqueWork("resolve_pending_links", ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val TAG = "link_resolution"
    }
}

@HiltWorker
class LinkResolutionWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val items: WishItemRepository,
    private val resolver: LinkResolver,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val itemId = inputData.getLong(KEY_ITEM_ID, -1).takeIf { it > 0 } ?: return Result.success()
        return when (PendingLinkResolution(items, resolver).process(itemId, runAttemptCount)) {
            PendingLinkResolution.Outcome.DONE -> Result.success()
            PendingLinkResolution.Outcome.RETRY -> Result.retry()
        }
    }

    companion object {
        const val KEY_ITEM_ID = "item_id"
    }
}

private val Context.linkResolutionState: DataStore<Preferences> by preferencesDataStore(name = "link_resolution")

/**
 * Schedules every item still waiting for resolution. The first run also re-resolves items that
 * were given a hash of the short link itself before resolution existed.
 */
@HiltWorker
class PendingLinksSweepWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val items: WishItemRepository,
    private val scheduler: LinkResolutionScheduler,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val state = applicationContext.linkResolutionState
        val legacySweepDone = state.data.first()[LEGACY_SWEEP_DONE] == true
        items.itemsNeedingLinkResolution(includeUnresolvedShortHashes = !legacySweepDone)
            .forEach(scheduler::schedule)
        if (!legacySweepDone) state.edit { it[LEGACY_SWEEP_DONE] = true }
        return Result.success()
    }

    private companion object {
        val LEGACY_SWEEP_DONE = booleanPreferencesKey("legacy_short_link_sweep_done")
    }
}
