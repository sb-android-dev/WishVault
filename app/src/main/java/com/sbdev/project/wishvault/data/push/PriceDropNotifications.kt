package com.sbdev.project.wishvault.data.push

import android.content.Context
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.reminders.Notifications
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Price-drop notification on the high-importance `price_drops` channel: the item's picture,
 * old → new price and the saving; tapping it opens the item.
 */
class AndroidPriceDropNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : PriceDropNotifier {

    override suspend fun show(alert: PriceDropAlert) {
        if (!Notifications.canPost(context)) return // asked for in 4.3.3; the drop is still saved
        val percent = ((alert.oldPrice - alert.newPrice) / alert.oldPrice * 100).roundToInt()
        val text = context.getString(
            R.string.notification_price_drop_text,
            Money.format(alert.oldPrice, alert.currency),
            Money.format(alert.newPrice, alert.currency),
            percent,
        )
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_PRICE_DROPS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_price_drop_title, alert.name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setLargeIcon(loadPicture(alert.imageUrl))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(Notifications.openItemIntent(context, alert.itemId, REQUEST_CODE_BASE + alert.itemId.toInt()))
            .setAutoCancel(true)
            .build()
        try {
            // Tagged so a drop and a target-date reminder for the same item don't replace each other.
            NotificationManagerCompat.from(context).notify(TAG, alert.itemId.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call.
        }
    }

    /** The item's photo (web or stored on the phone), or null if it can't be had quickly. */
    private suspend fun loadPicture(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return try {
            withTimeoutOrNull(IMAGE_TIMEOUT_MS) {
                val request = ImageRequest.Builder(context).data(url).size(PICTURE_PX).allowHardware(false).build()
                (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val TAG = "price_drop"
        const val REQUEST_CODE_BASE = 1_000_000
        const val PICTURE_PX = 256
        const val IMAGE_TIMEOUT_MS = 5_000L
    }
}
