package com.sbdev.project.wishvault.api

import com.sbdev.project.wishvault.api.auth.AccountDeletion
import com.sbdev.project.wishvault.api.auth.FirebaseUserPrincipal
import com.sbdev.project.wishvault.api.auth.IdentityProvider
import com.sbdev.project.wishvault.api.auth.InvalidTokenException
import com.sbdev.project.wishvault.api.auth.TokenVerificationUnavailableException
import com.sbdev.project.wishvault.api.auth.TokenVerifier
import com.sbdev.project.wishvault.api.auth.UserProvisioner
import com.sbdev.project.wishvault.api.config.DatabaseFactory
import com.sbdev.project.wishvault.api.jobs.DisabledPushSender
import com.sbdev.project.wishvault.api.jobs.PriceDropNotifier
import com.sbdev.project.wishvault.api.jobs.PriceRecorder
import com.sbdev.project.wishvault.api.plugins.ProtectionConfig
import com.sbdev.project.wishvault.api.prices.PriceObservationRepository
import com.sbdev.project.wishvault.api.prices.PriceObservationService
import com.sbdev.project.wishvault.api.repository.DeviceRepository
import com.sbdev.project.wishvault.api.repository.SyncRepository
import com.sbdev.project.wishvault.api.repository.SyncValidator
import com.sbdev.project.wishvault.api.repository.UserProfile
import com.sbdev.project.wishvault.api.repository.UserRepository
import com.sbdev.project.wishvault.api.routes.ReadinessCheck
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.jetbrains.exposed.v1.jdbc.Database
import org.koin.dsl.module
import java.security.KeyPairGenerator
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import javax.sql.DataSource

/** One migrated embedded PostgreSQL shared by every database test in the run. */
object TestDatabase {
    private val postgres: EmbeddedPostgres by lazy {
        EmbeddedPostgres.start().also { pg ->
            DatabaseFactory.migrate(pg.postgresDatabase)
            Runtime.getRuntime().addShutdownHook(Thread { pg.close() })
        }
    }

    val dataSource: DataSource get() = postgres.postgresDatabase
    val db: Database by lazy { DatabaseFactory.connect(dataSource) }
    fun jdbcUrl(): String = postgres.getJdbcUrl("postgres", "postgres")
}

/**
 * Accepts tokens of the form `good:<uid>[:<email>]`; `expired` is invalid and `outage` simulates
 * Google's keys being unreachable. Anything else is invalid.
 */
class FakeTokenVerifier : TokenVerifier {
    override suspend fun verify(idToken: String): FirebaseUserPrincipal {
        val parts = idToken.split(':')
        return when {
            parts[0] == "good" && parts.size >= 2 ->
                FirebaseUserPrincipal(uid = parts[1], email = parts.getOrNull(2), name = "Test User")
            idToken == "outage" -> throw TokenVerificationUnavailableException("keys unreachable")
            else -> throw InvalidTokenException("INVALID_ID_TOKEN")
        }
    }
}

class InMemoryUserRepository : UserRepository {
    val users = mutableMapOf<String, UserProfile>()
    val deleted = mutableSetOf<String>()
    var provisionCalls = 0

    override suspend fun provision(user: FirebaseUserPrincipal): Boolean {
        provisionCalls++
        if (user.uid in deleted) return false
        val createdAt = users[user.uid]?.createdAt ?: OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC)
        users[user.uid] = UserProfile(user.uid, user.email, user.name, createdAt)
        return true
    }

    override suspend fun markDeleted(uid: String) {
        deleted += uid
    }

    override suspend fun find(uid: String): UserProfile? = users[uid]

    override suspend fun delete(uid: String) {
        users.remove(uid)
    }
}

/** Records deleted sign-in accounts; set [failNext] to simulate Firebase being unreachable. */
class FakeIdentityProvider : IdentityProvider {
    val deleted = mutableListOf<String>()
    var failNext = false

    override suspend fun deleteUser(uid: String) {
        if (failNext) {
            failNext = false
            throw IllegalStateException("Firebase unreachable")
        }
        deleted += uid
    }
}

/** Replaces everything that talks to Firebase. Load after [appModule] to override nothing else. */
fun fakeFirebaseModule(identity: IdentityProvider = FakeIdentityProvider()) = module {
    single<TokenVerifier> { FakeTokenVerifier() }
    single<IdentityProvider> { identity }
}

/** Koin module with fakes for everything that needs a database or Firebase. */
fun fakeModule(
    users: UserRepository = InMemoryUserRepository(),
    ready: Boolean = true,
    protection: ProtectionConfig = ProtectionConfig(),
) = module {
    single { protection }
    single<ReadinessCheck> { ReadinessCheck { ready } }
    single<TokenVerifier> { FakeTokenVerifier() }
    single { users }
    single { UserProvisioner(users) }
    single { SyncRepository(TestDatabase.db) }
    single { SyncValidator() }
    single { DeviceRepository(TestDatabase.db) }
    single<IdentityProvider> { FakeIdentityProvider() }
    single { AccountDeletion(get(), get(), get()) }
    single {
        PriceObservationService(
            PriceObservationRepository(TestDatabase.db),
            PriceRecorder(TestDatabase.db),
            PriceDropNotifier(get(), DisabledPushSender()),
        )
    }
}

/** A syntactically valid service-account key with a freshly generated (useless) private key. */
fun fakeServiceAccountJson(projectId: String = "test-project"): String {
    val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
    // Newlines escaped as `\n`, as in a real key file's JSON.
    val body = Base64.getEncoder().encodeToString(key.encoded).chunked(64).joinToString("\\n")
    val pem = "-----BEGIN PRIVATE KEY-----\\n$body\\n-----END PRIVATE KEY-----\\n"
    return """
        {
          "type": "service_account",
          "project_id": "$projectId",
          "private_key_id": "test-key",
          "private_key": "$pem",
          "client_email": "firebase-adminsdk-test@$projectId.iam.gserviceaccount.com",
          "client_id": "1234567890",
          "token_uri": "https://oauth2.googleapis.com/token"
        }
    """.trimIndent()
}
