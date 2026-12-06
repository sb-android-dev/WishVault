package com.sbdev.project.wishvault.api.db

import com.sbdev.project.wishvault.api.TestDatabase
import com.sbdev.project.wishvault.api.routes.DatabaseReadinessCheck
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.migration.jdbc.MigrationUtils
import org.postgresql.ds.PGSimpleDataSource
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Runs the Flyway migrations on a real PostgreSQL and checks the Exposed mappings against it. */
class SchemaTest {

    private val db: Database get() = TestDatabase.db

    private val now: OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC)

    @Test
    fun `Exposed mappings match the migrated schema`() {
        val drift = transaction(db) {
            MigrationUtils.statementsRequiredForDatabaseMigration(
                Users, Wishlists, Categories, WishlistItems, PriceHistory, FcmTokens, JobRuns, ProductPrices,
            )
        }.filterNot { statement ->
            // Indexes and CHECK constraints live only in the SQL migrations on purpose (partial
            // indexes don't map to Exposed), so Exposed suggesting to drop them isn't drift.
            statement.startsWith("DROP INDEX") || DROP_CHECK.matches(statement)
        }
        assertEquals(emptyList(), drift, "Tables.kt and the Flyway migrations disagree")
    }

    @Test
    fun `items round-trip, with optional prices`() {
        val userId = newUser()
        val listId = newList(userId)
        val itemId = Uuid.random()
        transaction(db) {
            WishlistItems.insert {
                it[id] = itemId
                it[WishlistItems.userId] = userId
                it[WishlistItems.listId] = listId
                it[name] = "Headphones"
                it[note] = ""
                it[priority] = 2
                it[currentPrice] = BigDecimal("1899.00")
                it[status] = ItemStatus.ACTIVE.name
                it[isPurchased] = false
                it[createdAt] = now
                it[updatedAt] = now
                it[priceUpdatedAt] = now
            }
            val row = WishlistItems.selectAll().where { WishlistItems.id eq itemId }.single()
            assertEquals("Headphones", row[WishlistItems.name])
            assertEquals(BigDecimal("1899.00"), row[WishlistItems.currentPrice])
            assertNull(row[WishlistItems.targetPrice])
            assertNull(row[WishlistItems.lastCheckedAt])
        }
    }

    @Test
    fun `every write gets a newer change_seq`() {
        val userId = newUser()
        val listId = newList(userId)
        transaction(db) {
            val first = seqOf(listId)
            Wishlists.update({ Wishlists.id eq listId }) { it[name] = "Renamed" }
            val second = seqOf(listId)
            Wishlists.update({ Wishlists.id eq listId }) { it[deletedAt] = now }
            val third = seqOf(listId)
            assertTrue(first < second && second < third, "expected $first < $second < $third")
        }
    }

    @Test
    fun `status must be a known value`() {
        val userId = newUser()
        val listId = newList(userId)
        assertFailsWith<Exception> {
            transaction(db) {
                WishlistItems.insert {
                    it[id] = Uuid.random()
                    it[WishlistItems.userId] = userId
                    it[WishlistItems.listId] = listId
                    it[name] = "Bad"
                    it[note] = ""
                    it[priority] = 0
                    it[status] = "SOMETHING"
                    it[isPurchased] = false
                    it[createdAt] = now
                    it[updatedAt] = now
                    it[priceUpdatedAt] = now
                }
            }
        }
    }

    @Test
    fun `deleting a user removes all of their data`() {
        val userId = newUser()
        val listId = newList(userId)
        transaction(db) {
            FcmTokens.insert {
                it[token] = "token-$userId"
                it[FcmTokens.userId] = userId
                it[updatedAt] = now
            }
            Users.deleteWhere { Users.id eq userId }
            assertEquals(0, Wishlists.selectAll().where { Wishlists.id eq listId }.count())
            assertEquals(0, FcmTokens.selectAll().where { FcmTokens.userId eq userId }.count())
        }
    }

    @Test
    fun `readiness check succeeds against a live database and fails otherwise`() = runBlocking {
        assertTrue(DatabaseReadinessCheck(TestDatabase.dataSource).isReady())

        val unreachable = PGSimpleDataSource().apply {
            setURL("jdbc:postgresql://127.0.0.1:1/none?connectTimeout=1")
        }
        assertFalse(DatabaseReadinessCheck(unreachable).isReady())
    }

    private fun newUser(): String = transaction(db) {
        val uid = "uid-" + Uuid.random()
        Users.insert {
            it[id] = uid
            it[email] = "$uid@example.com"
        }
        uid
    }

    private fun newList(userId: String): Uuid = transaction(db) {
        val listId = Uuid.random()
        Wishlists.insert {
            it[id] = listId
            it[Wishlists.userId] = userId
            it[name] = "Wishlist"
            it[emoji] = ""
            it[sortIndex] = 0
            it[createdAt] = now
            it[updatedAt] = now
        }
        listId
    }

    private fun seqOf(listId: Uuid): Long =
        Wishlists.selectAll().where { Wishlists.id eq listId }.single()[Wishlists.changeSeq]

    private companion object {
        val DROP_CHECK = Regex("""^ALTER TABLE \w+ DROP CONSTRAINT \w+_check$""")
    }
}
