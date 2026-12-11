package com.sbdev.project.wishvault.data.sync

import android.util.Log
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Raised by the API client when the server answers 410 Gone: the signed-in account was deleted,
 * usually from another phone (its sign-in token stays valid for up to an hour).
 */
@Singleton
class AccountDeletedSignal @Inject constructor() {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events

    fun raise() {
        _events.tryEmit(Unit)
    }
}

/**
 * Signs out and clears this phone when its account turns out to be deleted, so it doesn't keep
 * showing (or trying to sync) the old data. The app then shows the sign-in screen.
 */
@Singleton
class AccountDeletionWatcher @Inject constructor(
    private val signal: AccountDeletedSignal,
    private val auth: AuthRepository,
    private val session: AccountSession,
    @ApplicationScope private val scope: CoroutineScope,
) {
    /** Call once from `Application.onCreate`. */
    fun start() {
        scope.launch {
            signal.events.collect {
                if (auth.currentUser.value == null) return@collect
                Log.i(TAG, "The account was deleted on the server; signing out and clearing this phone")
                session.clearDeletedAccount()
            }
        }
    }

    private companion object {
        const val TAG = "AccountDeletion"
    }
}
