package com.sbdev.project.wishvault.api.jobs

import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** Sends an FCM data message to some devices. */
fun interface PushSender {
    /** Returns the tokens FCM says are gone for good (uninstalled app, other project). */
    suspend fun send(tokens: List<String>, data: Map<String, String>): List<String>
}

/**
 * Data-only, high priority: the app's messaging service runs even when the app is closed, saves
 * the drop and builds the notification itself (see the app's PriceDropMessage).
 */
class FcmPushSender(private val messaging: FirebaseMessaging) : PushSender {

    override suspend fun send(tokens: List<String>, data: Map<String, String>): List<String> = withContext(Dispatchers.IO) {
        val message = MulticastMessage.builder()
            .addAllTokens(tokens)
            .putAllData(data)
            .setAndroidConfig(
                AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .setTtl(TimeUnit.DAYS.toMillis(TTL_DAYS))
                    .build(),
            )
            .build()
        val response = messaging.sendEachForMulticast(message)
        response.responses.mapIndexedNotNull { index, result ->
            tokens[index].takeIf { !result.isSuccessful && result.exception?.messagingErrorCode in GONE }
        }
    }

    private companion object {
        /** A phone offline longer than this gets no stale alert; the next sync still brings the price. */
        const val TTL_DAYS = 3L
        val GONE = setOf(MessagingErrorCode.UNREGISTERED, MessagingErrorCode.SENDER_ID_MISMATCH)
    }
}

/** Used when Firebase isn't configured (some tests, local runs without a key). */
class DisabledPushSender : PushSender {
    override suspend fun send(tokens: List<String>, data: Map<String, String>): List<String> {
        log.warn("Firebase isn't configured; price-drop push for {} device(s) not sent", tokens.size)
        return emptyList()
    }

    private companion object {
        val log = LoggerFactory.getLogger(DisabledPushSender::class.java)
    }
}

/** Tells the user's devices about a [PriceDrop] and forgets tokens FCM reports as gone. */
class PriceDropNotifier(
    private val devices: DeviceRepository,
    private val sender: PushSender,
) {
    /** Never throws: a failed push must not fail the sweep (the next sync still brings the price). */
    suspend fun notify(drop: PriceDrop) {
        try {
            val tokens = devices.tokensOf(drop.userId)
            if (tokens.isEmpty()) return
            val gone = sender.send(tokens, message(drop))
            if (gone.isNotEmpty()) {
                devices.removeTokens(gone)
                log.info("Removed {} FCM token(s) that are no longer registered", gone.size)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Price-drop push for item {} failed", drop.itemId, e)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(PriceDropNotifier::class.java)

        /** The app's PriceDropMessage contract; all values are strings, as FCM data requires. */
        fun message(drop: PriceDrop): Map<String, String> = buildMap {
            put("type", "price_drop")
            put("uid", drop.userId)
            put("itemId", drop.itemId.toString())
            put("newPrice", drop.newPrice.toPlainString())
            put("oldPrice", drop.oldPrice.toPlainString())
            drop.currency?.takeIf { it.isNotBlank() }?.let { put("currency", it) }
            put("checkedAt", drop.checkedAt.toInstant().toEpochMilli().toString())
        }
    }
}

/**
 * What the sweep does with a page it read: apply the price to every item tracking the product
 * ([PriceRecorder]) and push each drop to its owner's devices. Pages without a price change
 * nothing here (the check itself is recorded by the sweep).
 */
class RecordingSweepResults(
    private val recorder: PriceRecorder,
    private val notifier: PriceDropNotifier,
) : SweepResults {
    override suspend fun record(items: List<ClaimedItem>, result: FetchResult, checkedAt: OffsetDateTime) {
        if (result !is FetchResult.Found) return
        val drops = items.mapNotNull { recorder.apply(it, result, checkedAt) }
        drops.forEach { notifier.notify(it) }
    }
}
