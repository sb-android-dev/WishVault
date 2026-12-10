package com.sbdev.project.wishvault.data.push

import android.util.Log
import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/** The server's device-token calls; implemented by `WishVaultApi`. */
interface DeviceRemote {
    suspend fun registerDeviceToken(token: String, deviceModel: String?): ApiResult<Unit>
    suspend fun unregisterDeviceToken(token: String): ApiResult<Unit>
}

/** This phone's FCM registration token. */
interface PushTokenSource {
    /** The current token; null if it can't be had right now (e.g. Play services unavailable). */
    suspend fun token(): String?

    /** Invalidates the token; a new one is issued (and reported through `onNewToken`) later. */
    suspend fun deleteToken()
}

/** Which token the server has for which account, as last registered from this phone. */
data class RegisteredToken(val token: String, val uid: String)

interface PushTokenStore {
    suspend fun get(): RegisteredToken?
    suspend fun set(value: RegisteredToken?)
}

sealed interface PushRegistrationResult {
    data object Registered : PushRegistrationResult
    data object AlreadyRegistered : PushRegistrationResult

    /** Not signed in, or no token available; nothing to do now. */
    data object Skipped : PushRegistrationResult
    data class Failed(val error: ApiError) : PushRegistrationResult
}

/**
 * Keeps the server's record of this phone's FCM token current, so price-drop pushes reach it:
 * registered for the signed-in account after sign-in and whenever the token changes, and
 * removed on sign-out.
 */
@Singleton
class PushRegistration @Inject constructor(
    private val remote: DeviceRemote,
    private val tokens: PushTokenSource,
    private val store: PushTokenStore,
    private val auth: AuthRepository,
    private val deviceModel: DeviceModel,
) {
    suspend fun register(): PushRegistrationResult {
        val uid = auth.currentUser.value?.uid ?: return PushRegistrationResult.Skipped
        val token = tokens.token() ?: return PushRegistrationResult.Skipped
        val current = RegisteredToken(token, uid)
        if (store.get() == current) return PushRegistrationResult.AlreadyRegistered
        return when (val result = remote.registerDeviceToken(token, deviceModel.name())) {
            is ApiResult.Success -> {
                store.set(current)
                PushRegistrationResult.Registered
            }
            is ApiResult.Failure -> PushRegistrationResult.Failed(result.error)
        }
    }

    /**
     * On sign-out, while still signed in: removes the token from the account (best effort), then
     * deletes the token itself, so even if the server couldn't be reached it stops working and
     * this phone gets no more of the account's alerts. Never throws.
     */
    suspend fun unregister() {
        val registered = store.get()
        store.set(null)
        try {
            if (registered != null && registered.uid == auth.currentUser.value?.uid) {
                val result = remote.unregisterDeviceToken(registered.token)
                if (result is ApiResult.Failure) Log.w(TAG, "Couldn't unregister the push token: ${result.error}")
            }
            tokens.deleteToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't delete the push token", e)
        }
    }

    /**
     * After the account was deleted on the server (which dropped its tokens): forgets and deletes
     * this phone's token locally, without telling the server. Never throws.
     */
    suspend fun forget() {
        store.set(null)
        try {
            tokens.deleteToken()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't delete the push token", e)
        }
    }

    private companion object {
        const val TAG = "PushRegistration"
    }
}

/** `Manufacturer Model`, sent with the token so the account can tell its devices apart. */
fun interface DeviceModel {
    fun name(): String?
}
