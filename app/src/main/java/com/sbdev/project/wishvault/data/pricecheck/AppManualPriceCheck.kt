package com.sbdev.project.wishvault.data.pricecheck

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.PriceRemote
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.pricecheck.ManualPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.RationStore
import com.sbdev.project.wishvault.domain.pricecheck.RationedPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.ServerSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val MANUAL_OWNER = stringPreferencesKey("manual_owner")
private val MANUAL_NEXT = longPreferencesKey("manual_next_allowed_at")

/** "Check prices", rationed as [RationedPriceCheck] says: the server's slot when signed in. */
@Singleton
class AppManualPriceCheck @Inject constructor(
    @ApplicationContext context: Context,
    auth: AuthRepository,
    prices: PriceRemote,
    scheduler: PriceCheckScheduler,
) : ManualPriceCheck by RationedPriceCheck(
    currentUid = { auth.currentUser.value?.uid },
    uidFlow = auth.currentUser.map { it?.uid },
    server = {
        when (val result = prices.takeManualCheck()) {
            is ApiResult.Success -> ServerSlot(result.value.granted, result.value.nextAllowedAt)
            is ApiResult.Failure -> null
        }
    },
    store = object : RationStore {
        override val saved = context.priceCheckStore.data.map { prefs ->
            val owner = prefs[MANUAL_OWNER] ?: return@map null
            val next = prefs[MANUAL_NEXT] ?: return@map null
            owner to next
        }

        override suspend fun save(owner: String, nextAllowedAt: Long) {
            context.priceCheckStore.edit {
                it[MANUAL_OWNER] = owner
                it[MANUAL_NEXT] = nextAllowedAt
            }
        }
    },
    startCheck = scheduler::checkNow,
    now = System::currentTimeMillis,
)
