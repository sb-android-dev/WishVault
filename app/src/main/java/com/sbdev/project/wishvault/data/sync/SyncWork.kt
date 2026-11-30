package com.sbdev.project.wishvault.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * When sync runs: after local edits (debounced), at app start and after sign-in, and every few
 * hours. Always on a network connection, through WorkManager so it survives the app closing.
 */
@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: WishlistDatabase,
    private val auth: AuthRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val workManager get() = WorkManager.getInstance(context)
    private val localEdits = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Call once from `Application.onCreate`. */
    @OptIn(FlowPreview::class)
    fun start() {
        // App start (already signed in) and every sign-in.
        scope.launch {
            auth.currentUser.map { it?.uid }.distinctUntilChanged().filterNotNull().collect {
                schedulePeriodic()
                syncNow(ExistingWorkPolicy.KEEP)
            }
        }
        // Local edits: a newer pending change than any seen before. Uploads lower the value,
        // and local-only flags don't change `updated_at`, so neither triggers a sync.
        scope.launch {
            var newest: Long? = null
            var first = true
            db.syncDao.observeLatestPendingChange().collect { latest ->
                if (!first && latest != null && latest > (newest ?: Long.MIN_VALUE)) localEdits.tryEmit(Unit)
                if (latest != null) newest = maxOf(latest, newest ?: latest)
                first = false
            }
        }
        scope.launch {
            localEdits.debounce(EDIT_DEBOUNCE_MS).collect {
                // Runs after a sync in progress, so edits made during it aren't missed.
                if (auth.currentUser.value != null) syncNow(ExistingWorkPolicy.APPEND_OR_REPLACE)
            }
        }
    }

    fun syncNow(policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(ONE_OFF_WORK, policy, request)
    }

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(PERIODIC_HOURS, TimeUnit.HOURS)
            .setConstraints(networkConstraint())
            .addTag(TAG)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun networkConstraint() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private companion object {
        const val TAG = "sync"
        const val ONE_OFF_WORK = "sync_now"
        const val PERIODIC_WORK = "sync_periodic"
        const val PERIODIC_HOURS = 6L
        const val EDIT_DEBOUNCE_MS = 2_000L
    }
}

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: SyncEngine,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val outcome = engine.sync()
        Log.i(TAG, "Sync: $outcome")
        return when (outcome) {
            is SyncOutcome.Synced, SyncOutcome.NotSignedIn, SyncOutcome.OtherAccount -> Result.success()
            is SyncOutcome.Failed -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val TAG = "SyncWorker"
        const val MAX_ATTEMPTS = 5
    }
}
