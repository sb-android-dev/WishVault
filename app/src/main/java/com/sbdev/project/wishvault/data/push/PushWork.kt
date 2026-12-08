package com.sbdev.project.wishvault.data.push

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The FCM token from Firebase Messaging. */
class FirebasePushTokens @Inject constructor() : PushTokenSource {
    override suspend fun token(): String? = try {
        FirebaseMessaging.getInstance().token.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No FCM token available", e)
        null
    }

    override suspend fun deleteToken() {
        FirebaseMessaging.getInstance().deleteToken().await()
    }

    private companion object {
        const val TAG = "FirebasePushTokens"
    }
}

private val Context.pushStore: DataStore<Preferences> by preferencesDataStore(name = "push")

class DataStorePushTokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : PushTokenStore {
    override suspend fun get(): RegisteredToken? {
        val prefs = context.pushStore.data.first()
        val token = prefs[TOKEN] ?: return null
        val uid = prefs[UID] ?: return null
        return RegisteredToken(token, uid)
    }

    override suspend fun set(value: RegisteredToken?) {
        context.pushStore.edit { prefs ->
            if (value == null) {
                prefs.remove(TOKEN)
                prefs.remove(UID)
            } else {
                prefs[TOKEN] = value.token
                prefs[UID] = value.uid
            }
        }
    }

    private companion object {
        val TOKEN = stringPreferencesKey("registered_token")
        val UID = stringPreferencesKey("registered_uid")
    }
}

/** e.g. "motorola moto edge 30". */
class BuildDeviceModel @Inject constructor() : DeviceModel {
    override fun name(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
}

/** Runs [PushRegistration.register] on a connection: at sign-in, app start and token changes. */
@Singleton
class PushScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    /** Call once from `Application.onCreate`. */
    fun start() {
        scope.launch {
            auth.currentUser.map { it?.uid }.distinctUntilChanged().filterNotNull().collect { register() }
        }
    }

    fun register() {
        val request = OneTimeWorkRequestBuilder<PushTokenWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "push_token_register"
    }
}

@HiltWorker
class PushTokenWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val registration: PushRegistration,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val result = registration.register()
        Log.i(TAG, "Push token: $result")
        return when (result) {
            is PushRegistrationResult.Failed ->
                if (result.error.isRetryable && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
            else -> Result.success()
        }
    }

    private companion object {
        const val TAG = "PushTokenWorker"
        const val MAX_ATTEMPTS = 5
    }
}

/** Receives FCM token changes, price-drop and back-in-stock messages. */
@AndroidEntryPoint
class WishVaultMessagingService : FirebaseMessagingService() {

    @Inject lateinit var scheduler: PushScheduler
    @Inject lateinit var priceDrops: PriceDropHandler
    @Inject lateinit var backInStock: BackInStockHandler

    override fun onNewToken(token: String) {
        scheduler.register()
    }

    /**
     * Runs on a background thread, also when the app isn't running; FCM allows several seconds,
     * which saving the drop and building the notification fit in.
     */
    override fun onMessageReceived(message: RemoteMessage) {
        val outcome = runBlocking {
            when (message.data["type"]) {
                BackInStockMessage.TYPE -> backInStock.handle(message.data)
                else -> priceDrops.handle(message.data)
            }
        }
        Log.i(TAG, "Push ${message.data["type"]}: $outcome")
    }

    private companion object {
        const val TAG = "WishVaultMessaging"
    }
}
