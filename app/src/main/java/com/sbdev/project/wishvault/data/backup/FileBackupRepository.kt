package com.sbdev.project.wishvault.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.sbdev.project.wishvault.data.local.CategoryEntity
import com.sbdev.project.wishvault.data.local.PendingDeletionEntity
import com.sbdev.project.wishvault.data.local.PriceHistoryEntity
import com.sbdev.project.wishvault.data.local.SyncEntityType
import com.sbdev.project.wishvault.data.local.WishItemEntity
import com.sbdev.project.wishvault.data.local.WishItemWithCategory
import com.sbdev.project.wishvault.data.local.WishlistDatabase
import com.sbdev.project.wishvault.data.local.WishlistEntity
import com.sbdev.project.wishvault.data.local.insertDefaultWishlist
import com.sbdev.project.wishvault.data.local.newSyncId
import com.sbdev.project.wishvault.domain.model.SyncStatus
import com.sbdev.project.wishvault.domain.repository.BackupRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.url.LinkIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    val exportedAt: Long,
    val lists: List<BackupList>,
    val categories: List<BackupCategory>,
    val items: List<BackupItem>,
    val priceHistory: List<BackupPrice> = emptyList(),
) {
    companion object {
        /** Stable file-format ID; kept from "My Wishlist" so older backups still restore. */
        const val FORMAT = "mywishlist-backup"
        const val CURRENT_VERSION = 1
    }
}

@Serializable data class BackupList(val id: Long, val name: String, val emoji: String, val createdAt: Long, val sortIndex: Int)
@Serializable data class BackupCategory(val id: Long, val name: String, val color: Int, val background: Int, val icon: String)
@Serializable data class BackupPrice(val itemId: Long, val price: Double, val recordedAt: Long)

@Serializable
data class BackupItem(
    val id: Long,
    val listId: Long,
    val name: String,
    val price: Double,
    val categoryId: Long,
    val note: String = "",
    val link: String = "",
    val priority: Int = 1,
    val isPurchased: Boolean = false,
    val purchasedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val targetDate: Long? = null,
    val targetPrice: Double? = null,
    val imageUrl: String? = null,
    // Added with database v7; optional so older backups still restore.
    val initialPrice: Double? = null,
    val previousPrice: Double? = null,
    val currency: String? = null,
    val hasUnreadDrop: Boolean = false,
    val isAlertDismissed: Boolean = false,
    val lastCheckedAt: Long? = null,
)

/**
 * JSON backup/restore and CSV export through the Storage Access Framework.
 * Restoring replaces all data. Locally stored photos are not included in backups
 * (only remote image URLs are kept).
 */
@Singleton
class FileBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: WishlistDatabase,
    private val settings: SettingsRepository,
) : BackupRepository {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun exportJson(target: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val backup = createBackup()
            write(target, json.encodeToString(BackupFile.serializer(), backup))
            backup.items.size
        }
    }

    override suspend fun importJson(source: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(source)?.bufferedReader()?.use { it.readText() }
                ?: error("Couldn't open the file")
            val backup = decode(text)
            restore(backup)
            backup.items.size
        }
    }

    override suspend fun exportCsv(target: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val lists = db.wishlistDao.getAll().associate { it.id to it.name }
            val items = db.itemDao.getAll()
            val csv = itemsCsv(lists, items, settings.settings.first().currencyCode)
            write(target, csv)
            items.size
        }
    }

    internal fun decode(text: String): BackupFile {
        val backup = runCatching { json.decodeFromString(BackupFile.serializer(), text) }
            .getOrElse { throw IllegalArgumentException("This isn't a WishVault backup file") }
        require(backup.format == BackupFile.FORMAT) { "This isn't a WishVault backup file" }
        require(backup.version <= BackupFile.CURRENT_VERSION) { "This backup was made by a newer version of the app" }
        return backup
    }

    private suspend fun createBackup(): BackupFile {
        val items = db.itemDao.getAll().map { it.item }
        return BackupFile(
            exportedAt = System.currentTimeMillis(),
            lists = db.wishlistDao.getAll().map { BackupList(it.id, it.name, it.emoji, it.createdAt, it.sortIndex) },
            categories = db.categoryDao.getAll().map { BackupCategory(it.id ?: 0, it.name, it.color, it.background, it.icon) },
            items = items.map { i ->
                BackupItem(
                    id = i.id ?: 0, listId = i.listId, name = i.name, price = i.price, categoryId = i.categoryId,
                    note = i.note, link = i.link, priority = i.priority, isPurchased = i.isPurchased,
                    purchasedAt = i.purchasedAt, createdAt = i.createdAt, updatedAt = i.updatedAt,
                    targetDate = i.targetDate, targetPrice = i.targetPrice,
                    imageUrl = i.imageUrl?.takeIf { it.startsWith("http") },
                    initialPrice = i.initialPrice, previousPrice = i.previousPrice, currency = i.currency,
                    hasUnreadDrop = i.hasUnreadDrop, isAlertDismissed = i.isAlertDismissed, lastCheckedAt = i.lastCheckedAt,
                )
            },
            priceHistory = db.priceHistoryDao.getAll().map { BackupPrice(it.itemId, it.price, it.recordedAt) },
        )
    }

    private suspend fun restore(backup: BackupFile) {
        val categoryIds = backup.categories.map { it.id }.toSet()
        val listIds = backup.lists.map { it.id }.toSet()
        val fallbackCategory = backup.categories.firstOrNull()?.id
        require(backup.items.isEmpty() || fallbackCategory != null) { "Backup has items but no categories" }

        val now = System.currentTimeMillis()
        db.withTransaction {
            // A restore replaces the account's data everywhere: the rows being replaced are
            // deleted on the server too (their replacements are uploaded as new rows).
            db.syncDao.addDeletions(
                db.wishlistDao.getAll().map { PendingDeletionEntity(SyncEntityType.LIST.name, it.uuid, now) } +
                    db.categoryDao.getAll().map { PendingDeletionEntity(SyncEntityType.CATEGORY.name, it.uuid, now) } +
                    db.itemDao.getAll().map { PendingDeletionEntity(SyncEntityType.ITEM.name, it.item.uuid, now) }
            )
            db.priceHistoryDao.deleteAll()
            db.itemDao.deleteAll()
            db.categoryDao.deleteAll()
            db.wishlistDao.deleteAll()

            // Restored rows get new server IDs and are uploaded as new on the next sync.
            db.wishlistDao.insertAll(
                backup.lists.map {
                    WishlistEntity(
                        id = it.id, uuid = newSyncId(), name = it.name, emoji = it.emoji, createdAt = it.createdAt,
                        updatedAt = now, sortIndex = it.sortIndex, syncStatus = SyncStatus.PENDING.name,
                    )
                }
            )
            if (1L !in listIds) insertDefaultWishlist(db.openHelper.writableDatabase)
            db.categoryDao.insertAll(
                backup.categories.map {
                    CategoryEntity(
                        id = it.id, uuid = newSyncId(), name = it.name, color = it.color, background = it.background,
                        icon = it.icon, createdAt = now, updatedAt = now, syncStatus = SyncStatus.PENDING.name,
                    )
                }
            )
            db.itemDao.insertAll(
                backup.items.map { i ->
                    val identity = LinkIdentity.of(i.link)
                    WishItemEntity(
                        id = i.id, uuid = newSyncId(), name = i.name, price = i.price,
                        categoryId = if (i.categoryId in categoryIds) i.categoryId else fallbackCategory!!,
                        note = i.note, link = i.link,
                        listId = if (i.listId in listIds) i.listId else 1L,
                        priority = i.priority.coerceIn(0, 2), isPurchased = i.isPurchased, purchasedAt = i.purchasedAt,
                        createdAt = i.createdAt, updatedAt = i.updatedAt, targetDate = i.targetDate,
                        targetPrice = i.targetPrice, imageUrl = i.imageUrl,
                        initialPrice = i.initialPrice ?: i.price, previousPrice = i.previousPrice, currency = i.currency,
                        normalizedUrl = identity.normalizedUrl, productHash = identity.productHash,
                        hasUnreadDrop = i.hasUnreadDrop, isAlertDismissed = i.isAlertDismissed,
                        lastCheckedAt = i.lastCheckedAt, syncStatus = SyncStatus.PENDING.name,
                        priceUpdatedAt = i.updatedAt,
                    )
                }
            )
            val itemIds = backup.items.map { it.id }.toSet()
            db.priceHistoryDao.insertAll(
                backup.priceHistory.filter { it.itemId in itemIds }
                    .map { PriceHistoryEntity(itemId = it.itemId, price = it.price, recordedAt = it.recordedAt) }
            )
        }
    }

    private fun write(target: Uri, content: String) {
        context.contentResolver.openOutputStream(target, "wt")?.bufferedWriter()?.use { it.write(content) }
            ?: error("Couldn't write to the file")
    }

    companion object {
        /** The CSV export: one row per item, prices with their currency ([appCurrency] when the item has none). */
        fun itemsCsv(lists: Map<Long, String>, items: List<WishItemWithCategory>, appCurrency: String): String = buildString {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            fun date(millis: Long?) = millis?.let { dateFormat.format(Date(it)) } ?: ""
            appendLine(
                listOf("List", "Name", "Price", "Currency", "Category", "Priority", "Purchased", "Purchased on",
                    "Target price", "Target date", "Added on", "Link", "Note").joinToString(",")
            )
            items.forEach { row ->
                val i = row.item
                appendLine(
                    listOf(
                        lists[i.listId].orEmpty(), i.name, i.price.toString(), i.currency ?: appCurrency, row.category?.name.orEmpty(),
                        listOf("Low", "Medium", "High").getOrElse(i.priority) { "Medium" },
                        if (i.isPurchased) "Yes" else "No", date(i.purchasedAt),
                        i.targetPrice?.toString().orEmpty(), date(i.targetDate), date(i.createdAt), i.link, i.note,
                    ).joinToString(",") { csvEscape(it) }
                )
            }
        }

        fun csvEscape(value: String): String =
            if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"${value.replace("\"", "\"\"")}\""
            else value
    }
}
