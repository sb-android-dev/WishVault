package com.sbdev.project.wishvault.data.sync

import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.local.clearAndSeed
import com.sbdev.project.wishvault.data.media.ImageStorage
import com.sbdev.project.wishvault.data.push.PushRegistration
import com.sbdev.project.wishvault.data.remote.AccountRemote
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.reminders.ReminderScheduler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** What signing out would lose. */
data class SignOutCheck(
    /** Local changes that couldn't be uploaded (offline, or refused by the server). */
    val unsyncedChanges: Int,
    /** Items with a photo picked or taken in the app; those photos aren't backed up yet (4.2.4). */
    val localPhotos: Int,
)

/**
 * Sign-out for per-account data: upload what's pending, then sign out and clear this phone's
 * copy, so the next account (or the same one) starts from its own server data.
 */
@Singleton
class AccountSession @Inject constructor(
    private val engine: SyncEngine,
    private val auth: AuthRepository,
    private val db: WishlistDatabase,
    private val push: PushRegistration,
    private val remote: AccountRemote,
) {
    suspend fun localPhotoCount(): Int = db.itemDao.countLocalPhotos()

    /** Uploads pending changes and reports what would still be lost. */
    suspend fun prepareSignOut(): SignOutCheck {
        engine.sync()
        return SignOutCheck(unsyncedChanges = db.syncDao.countPending(), localPhotos = localPhotoCount())
    }

    /**
     * Stops this phone's price-drop pushes for the account, signs out, then clears local data.
     * Not cancellable: the screen that started it goes away as soon as the user is signed out.
     * Signing out before clearing means no sync can upload the fresh defaults to the old account.
     */
    suspend fun signOut() = withContext(NonCancellable) {
        withTimeoutOrNull(UNREGISTER_TIMEOUT_MS) { push.unregister() }
        auth.signOut()
        engine.resetLocalData()
    }

    /**
     * Deletes the account on the server (all its data, then the sign-in account), then signs out
     * and clears this phone's copy like [signOut]. On failure nothing changes, so the user can try
     * again. Not cancellable: once the server may have deleted the account, the phone must follow.
     * The server side is idempotent: retrying after a lost response deletes again and succeeds.
     */
    suspend fun deleteAccount(): ApiResult<Unit> = withContext(NonCancellable) {
        val result = remote.deleteAccount()
        if (result is ApiResult.Success) clearDeletedAccount()
        result
    }

    /**
     * The account no longer exists on the server (deleted here, or on another phone): signs out
     * and clears this phone's copy. Nothing is uploaded: there is no account to upload to.
     */
    suspend fun clearDeletedAccount() = withContext(NonCancellable) {
        push.forget() // the server already dropped this account's tokens
        auth.signOut()
        engine.resetLocalData()
    }

    private companion object {
        /** Long enough for a normal call; sign-out doesn't wait for a sleeping server to wake. */
        const val UNREGISTER_TIMEOUT_MS = 15_000L
    }
}

/** [LocalDataReset] for the app: database, stored photos and scheduled reminders. */
class AppLocalDataReset @Inject constructor(
    private val db: WishlistDatabase,
    private val images: ImageStorage,
    private val reminders: ReminderScheduler,
) : LocalDataReset {
    override suspend fun reset() {
        db.clearAndSeed()
        images.deleteAll()
        reminders.resyncAll()
    }
}
