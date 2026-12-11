package com.sbdev.project.wishvault.api.repository

import com.sbdev.project.wishvault.api.TestDatabase
import com.sbdev.project.wishvault.api.auth.FirebaseUserPrincipal
import com.sbdev.project.wishvault.api.db.DeletedAccounts
import com.sbdev.project.wishvault.api.db.Users
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class UserRepositoryTest {

    private val repository = ExposedUserRepository(TestDatabase.db)

    private fun newUid() = "uid-" + Uuid.random()

    private fun lastSeen(uid: String): OffsetDateTime = transaction(TestDatabase.db) {
        Users.selectAll().where { Users.id eq uid }.single()[Users.lastSeenAt]
    }

    private fun rowCount(uid: String): Long = transaction(TestDatabase.db) {
        Users.selectAll().where { Users.id eq uid }.count()
    }

    private fun ageLastSeen(uid: String, interval: String) = transaction(TestDatabase.db) {
        exec("UPDATE users SET last_seen_at = CURRENT_TIMESTAMP - INTERVAL '$interval' WHERE id = '$uid'")
    }

    @Test
    fun `first request creates the user`() = runBlocking {
        val uid = newUid()
        repository.provision(FirebaseUserPrincipal(uid, "ada@example.com", "Ada"))

        val profile = repository.find(uid)!!
        assertEquals("ada@example.com", profile.email)
        assertEquals("Ada", profile.displayName)
    }

    @Test
    fun `provisioning is idempotent, even concurrently`() = runBlocking {
        val uid = newUid()
        val user = FirebaseUserPrincipal(uid, "a@example.com", null)
        (1..5).map { async { repository.provision(user) } }.awaitAll()
        assertEquals(1, rowCount(uid))
    }

    @Test
    fun `changed email and name are written`() = runBlocking {
        val uid = newUid()
        repository.provision(FirebaseUserPrincipal(uid, "old@example.com", "Old"))
        repository.provision(FirebaseUserPrincipal(uid, "new@example.com", "New"))

        val profile = repository.find(uid)!!
        assertEquals("new@example.com", profile.email)
        assertEquals("New", profile.displayName)
    }

    @Test
    fun `unchanged user seen recently is not rewritten`() = runBlocking {
        val uid = newUid()
        val user = FirebaseUserPrincipal(uid, "a@example.com", "A")
        repository.provision(user)
        ageLastSeen(uid, "10 minutes")
        val before = lastSeen(uid)

        repository.provision(user)
        assertEquals(before, lastSeen(uid))
    }

    @Test
    fun `last_seen_at refreshes after an hour`() = runBlocking {
        val uid = newUid()
        val user = FirebaseUserPrincipal(uid, "a@example.com", "A")
        repository.provision(user)
        ageLastSeen(uid, "2 hours")
        val before = lastSeen(uid)

        repository.provision(user)
        assertNotEquals(before, lastSeen(uid))
    }

    @Test
    fun `users without an email are stored with NULL`() = runBlocking {
        val uid = newUid()
        repository.provision(FirebaseUserPrincipal(uid, null, null))
        assertNull(repository.find(uid)!!.email)
    }

    @Test
    fun `unknown user is null`() = runBlocking {
        assertNull(repository.find(newUid()))
    }

    @Test
    fun `a deleted account is not provisioned again`() = runBlocking {
        val uid = newUid()
        assertTrue(repository.provision(FirebaseUserPrincipal(uid, "ada@example.com", "Ada")))
        repository.delete(uid)
        repository.markDeleted(uid)
        repository.markDeleted(uid) // a retried deletion

        assertFalse(repository.provision(FirebaseUserPrincipal(uid, "ada@example.com", "Ada")))
        assertEquals(0, rowCount(uid))
    }

    @Test
    fun `deletions older than a week are forgotten`() = runBlocking {
        val old = newUid()
        repository.markDeleted(old)
        transaction(TestDatabase.db) {
            exec("UPDATE deleted_accounts SET deleted_at = CURRENT_TIMESTAMP - INTERVAL '8 days' WHERE user_id = '$old'")
        }
        repository.markDeleted(newUid()) // the next deletion tidies up

        assertEquals(0, transaction(TestDatabase.db) { DeletedAccounts.selectAll().where { DeletedAccounts.userId eq old }.count() })
    }
}
