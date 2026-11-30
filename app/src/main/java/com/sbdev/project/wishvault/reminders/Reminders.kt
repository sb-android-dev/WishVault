package com.sbdev.project.wishvault.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sbdev.project.wishvault.MainActivity
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Dates
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.domain.model.WishItem
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules a notification at 9:00 on the day before an item's target date (or on the day
 * itself if that's already past). One unique WorkManager job per item.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: WishlistDatabase,
) {
    private val workManager get() = WorkManager.getInstance(context)

    fun sync(item: WishItem) = sync(item.id, item.targetDate, item.isPurchased)

    fun sync(itemId: Long, targetDate: Long?, purchased: Boolean) {
        val trigger = targetDate?.takeIf { !purchased }?.let { triggerTime(it) }
        if (trigger == null) {
            cancel(itemId)
            return
        }
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay((trigger - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_ITEM_ID to itemId))
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(workName(itemId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(itemId: Long) {
        workManager.cancelUniqueWork(workName(itemId))
    }

    /** Re-creates all reminders, e.g. after restoring a backup. */
    suspend fun resyncAll() {
        workManager.cancelAllWorkByTag(TAG)
        db.itemDao.getPendingWithTargetDate().forEach { sync(it.id ?: return@forEach, it.targetDate, it.isPurchased) }
    }

    /** Null if the reminder moment (9:00 on the target day) has already passed. */
    private fun triggerTime(targetDate: Long): Long? {
        val zone = ZoneId.systemDefault()
        val day = Dates.toLocalDate(targetDate)
        val now = LocalDateTime.now(zone)
        val dayBefore = day.minusDays(1).atTime(9, 0)
        val onDay = day.atTime(9, 0)
        val moment = when {
            dayBefore.isAfter(now) -> dayBefore
            onDay.isAfter(now) -> onDay
            else -> return null
        }
        return moment.atZone(zone).toInstant().toEpochMilli()
    }

    private fun workName(itemId: Long) = "reminder_$itemId"

    companion object {
        private const val TAG = "item_reminder"
    }
}

@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val db: WishlistDatabase,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ITEM_ID, -1)
        val item = db.itemDao.getEntity(id) ?: return Result.success()
        val targetDate = item.targetDate
        if (item.isPurchased || targetDate == null) return Result.success()

        val days = Dates.daysUntil(targetDate)
        val text = when {
            days <= 0 -> applicationContext.getString(R.string.reminder_today)
            days == 1L -> applicationContext.getString(R.string.reminder_tomorrow)
            else -> applicationContext.getString(R.string.reminder_on, Dates.formatDate(targetDate))
        }
        Notifications.showReminder(applicationContext, id, item.name, text)
        return Result.success()
    }

    companion object {
        const val KEY_ITEM_ID = "item_id"
    }
}

object Notifications {
    const val CHANNEL_REMINDERS = "reminders"

    const val CHANNEL_PRICE_DROPS = "price_drops"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val reminders = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.channel_reminders),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_reminders_desc) }
        val priceDrops = NotificationChannel(
            CHANNEL_PRICE_DROPS,
            context.getString(R.string.channel_price_drops),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.channel_price_drops_desc) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(reminders, priceDrops))
    }

    /** Opens the item's detail screen. */
    fun openItemIntent(context: Context, itemId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_ITEM
            putExtra(MainActivity.EXTRA_ITEM_ID, itemId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun showReminder(context: Context, itemId: Long, title: String, text: String) {
        if (!canPost(context)) return
        val pending = openItemIntent(context, itemId, itemId.toInt())
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(itemId.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }
}
