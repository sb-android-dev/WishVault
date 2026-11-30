package com.sbdev.project.wishvault.data.notifications

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sbdev.project.wishvault.data.repository.Clock
import com.sbdev.project.wishvault.reminders.Notifications
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Why the app is asking; picks the explanation shown before the system dialog. */
enum class PromptReason { FIRST_WISH, TARGET_PRICE, TARGET_DATE }

/** What the user said before. */
data class PromptMemory(
    /** "Not now": don't ask again before this time (epoch millis). */
    val snoozedUntil: Long = 0,
    /** Denied in the system dialog: never ask again (Settings shows how to turn it on). */
    val denied: Boolean = false,
)

interface PromptMemoryStore {
    suspend fun get(): PromptMemory
    suspend fun set(memory: PromptMemory)
}

/** Whether the app still needs the notification permission (Android 13+ and not granted). */
fun interface NotificationPermission {
    fun needed(): Boolean
}

/**
 * Asks for the notification permission at a moment it makes sense (after saving the first wish,
 * or setting a target price or date), with a short explanation first, and never nags: "Not now"
 * waits [SNOOZE_MS], a denial in the system dialog stops asking.
 *
 * Screens call [consider]; the app's root shows the explanation while [request] is set.
 */
@Singleton
class NotificationPromptController @Inject constructor(
    private val permission: NotificationPermission,
    private val memory: PromptMemoryStore,
    private val clock: Clock,
) {
    private val _request = MutableStateFlow<PromptReason?>(null)
    val request: StateFlow<PromptReason?> = _request

    suspend fun consider(reason: PromptReason) {
        if (_request.value != null || !permission.needed()) return
        val remembered = memory.get()
        if (remembered.denied || clock.now() < remembered.snoozedUntil) return
        _request.value = reason
    }

    suspend fun notNow() {
        _request.value = null
        memory.set(memory.get().copy(snoozedUntil = clock.now() + SNOOZE_MS))
    }

    /** Result of the system dialog. */
    suspend fun onPermissionResult(granted: Boolean) {
        _request.value = null
        if (!granted) memory.set(memory.get().copy(denied = true))
    }

    companion object {
        const val SNOOZE_MS = 30L * 24 * 60 * 60 * 1000
    }
}

private val Context.promptStore: DataStore<Preferences> by preferencesDataStore(name = "notification_prompt")

class DataStorePromptMemoryStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : PromptMemoryStore {
    override suspend fun get(): PromptMemory {
        val prefs = context.promptStore.data.first()
        return PromptMemory(snoozedUntil = prefs[SNOOZED_UNTIL] ?: 0, denied = prefs[DENIED] ?: false)
    }

    override suspend fun set(memory: PromptMemory) {
        context.promptStore.edit {
            it[SNOOZED_UNTIL] = memory.snoozedUntil
            it[DENIED] = memory.denied
        }
    }

    private companion object {
        val SNOOZED_UNTIL = longPreferencesKey("snoozed_until")
        val DENIED = booleanPreferencesKey("denied")
    }
}

class AndroidNotificationPermission @Inject constructor(
    @ApplicationContext private val context: Context,
) : NotificationPermission {
    override fun needed(): Boolean = !Notifications.canPost(context)
}
