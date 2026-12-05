package com.sbdev.project.wishvault.api.repository

import com.sbdev.project.wishvault.api.auth.FirebaseUserPrincipal
import com.sbdev.project.wishvault.api.db.Users
import com.sbdev.project.wishvault.api.db.query
import org.jetbrains.exposed.v1.core.VarCharColumnType
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.OffsetDateTime

data class UserProfile(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val createdAt: OffsetDateTime,
    /** Sees the app's Developer tools. */
    val developer: Boolean = false,
)

interface UserRepository {
    /**
     * Creates the user on first sight (just-in-time provisioning) and keeps their email and name
     * current. Safe to call repeatedly and concurrently.
     */
    suspend fun provision(user: FirebaseUserPrincipal)

    suspend fun find(uid: String): UserProfile?

    /** Deletes the user and, through cascading foreign keys, everything they own. */
    suspend fun delete(uid: String)
}

class ExposedUserRepository(private val db: Database) : UserRepository {

    override suspend fun provision(user: FirebaseUserPrincipal) {
        db.query {
            // Writes only when something changed or last_seen_at is over an hour old, so routine
            // requests don't each rewrite the row.
            exec(
                """
                INSERT INTO users (id, email, display_name) VALUES (?, ?, ?)
                ON CONFLICT (id) DO UPDATE
                    SET email = EXCLUDED.email,
                        display_name = EXCLUDED.display_name,
                        last_seen_at = CURRENT_TIMESTAMP
                    WHERE users.email IS DISTINCT FROM EXCLUDED.email
                       OR users.display_name IS DISTINCT FROM EXCLUDED.display_name
                       OR users.last_seen_at < CURRENT_TIMESTAMP - INTERVAL '1 hour'
                """.trimIndent(),
                // Fresh column types: Exposed marks a parameter's type nullable when binding, and
                // the tables' own column types are shared, so passing those would corrupt them.
                listOf(
                    VarCharColumnType(128) to user.uid,
                    VarCharColumnType(320).apply { nullable = true } to user.email,
                    VarCharColumnType(255).apply { nullable = true } to user.name,
                ),
            )
        }
    }

    override suspend fun delete(uid: String) {
        db.query { Users.deleteWhere { Users.id eq uid } }
    }

    override suspend fun find(uid: String): UserProfile? = db.query {
        Users.selectAll().where { Users.id eq uid }.singleOrNull()?.let {
            UserProfile(
                uid = it[Users.id],
                email = it[Users.email],
                displayName = it[Users.displayName],
                createdAt = it[Users.createdAt],
                developer = it[Users.developer],
            )
        }
    }
}
