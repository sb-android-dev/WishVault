package com.sbdev.project.wishvault.data.pricecheck

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.PriceRemote
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.pricecheck.LastPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.ManualPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.PriceCheckServer
import com.sbdev.project.wishvault.domain.pricecheck.RationStore
import com.sbdev.project.wishvault.domain.pricecheck.RationedPriceCheck
import com.sbdev.project.wishvault.domain.pricecheck.SavedPriceChecks
import com.sbdev.project.wishvault.domain.pricecheck.ServerSlot
import com.sbdev.project.wishvault.domain.pricecheck.ServerStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val MANUAL_OWNER = stringPreferencesKey("manual_owner")
private val MANUAL_NEXT = longPreferencesKey("manual_next_allowed_at")
private val LAST_CHECK_AT = longPreferencesKey("last_check_at")
private val LAST_CHECK_MANUAL = booleanPreferencesKey("last_check_manual")

/** "Check prices" and the account's last check, as [RationedPriceCheck] says, with the server's API. */
@Singleton
class AppManualPriceCheck @Inject constructor(
    @ApplicationContext context: Context,
    auth: AuthRepository,
    prices: PriceRemote,
    scheduler: PriceCheckScheduler,
) : ManualPriceCheck by RationedPriceCheck(
    currentUid = { auth.currentUser.value?.uid },
    uidFlow = auth.currentUser.map { it?.uid },
    server = ApiPriceCheckServer(prices),
    store = DataStoreRationStore(context),
    startCheck = scheduler::checkNow,
)

private class ApiPriceCheckServer(private val prices: PriceRemote) : PriceCheckServer {
    override suspend fun takeSlot(): ServerSlot? = when (val result = prices.takeManualCheck()) {
        is ApiResult.Success -> ServerSlot(result.value.granted, result.value.nextAllowedAt)
        is ApiResult.Failure -> null
    }

    override suspend fun status(): ServerStatus? = when (val result = prices.checkStatus()) {
        is ApiResult.Success -> with(result.value) {
            ServerStatus(lastCheckAt?.let { LastPriceCheck(it, manual = lastCheckKind == "MANUAL") }, nextManualCheckAt)
        }
        is ApiResult.Failure -> null
    }

    override suspend fun reportCheck(check: LastPriceCheck) {
        prices.reportCheck(manual = check.manual, finishedAt = check.at)
    }
}

private class DataStoreRationStore(private val context: Context) : RationStore {
    override val saved = context.priceCheckStore.data.map(::read)

    override suspend fun update(transform: (SavedPriceChecks?) -> SavedPriceChecks) {
        context.priceCheckStore.edit { prefs -> write(prefs, transform(read(prefs))) }
    }

    private fun read(prefs: Preferences): SavedPriceChecks? {
        val owner = prefs[MANUAL_OWNER] ?: return null
        val last = prefs[LAST_CHECK_AT]?.let { LastPriceCheck(it, prefs[LAST_CHECK_MANUAL] == true) }
        return SavedPriceChecks(owner, prefs[MANUAL_NEXT], last)
    }

    private fun write(prefs: MutablePreferences, value: SavedPriceChecks) {
        prefs[MANUAL_OWNER] = value.owner
        if (value.nextAllowedAt != null) prefs[MANUAL_NEXT] = value.nextAllowedAt else prefs.remove(MANUAL_NEXT)
        if (value.lastCheck != null) {
            prefs[LAST_CHECK_AT] = value.lastCheck.at
            prefs[LAST_CHECK_MANUAL] = value.lastCheck.manual
        } else {
            prefs.remove(LAST_CHECK_AT)
            prefs.remove(LAST_CHECK_MANUAL)
        }
    }
}
