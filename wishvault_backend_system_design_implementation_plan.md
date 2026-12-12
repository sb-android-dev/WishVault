# WishVault: System Design & Backend Implementation Plan

A comprehensive, end-to-end architecture plan for **WishVault**, showcasing senior-level system design patterns (stateless JWT authentication, relational data modeling, serverless database resilience, idempotent background processing, and push notification fan-out) built on a **$0 budget stack** (Kotlin Ktor 3.6.1, Neon PostgreSQL, Firebase Auth & FCM, GitHub Actions, and Android Credential Manager).

---

## 1. System Overview & Tech Stack

```
                                  +-----------------------+
                                  |   Google Identity     |
                                  +-----------+-----------+
                                              |
                                              v (ID Token)
+-------------------+             +-----------+-----------+             +-----------------------+
|  Android Client   |  Bearer JWT |    Ktor 3.6.1 Server  |  Pooled DB  |    Neon PostgreSQL    |
| (Jetpack Compose, +------------>+ (Stateless Auth,      +------------>+ (Users, Items,        |
|  Credential Mgr,  |             |  REST API, Scraper)   |             |  History, FCM Tokens) |
|  FCM, OkHttp)     |             +-----------+-----------+             +-----------------------+
+-------------------+                         |
          ^                                   | FCM Multicast
          |                                   v
+---------+---------+             +-----------+-----------+             +-----------------------+
| System Tray Push  |<------------+  Firebase Cloud       |<------------+  GitHub Actions Cron   |
| (Price Drop Alert)|             |  Messaging (FCM)      |  POST Cron  |  (Sweep Triggering)   |
+-------------------+             +-----------------------+  + Header   +-----------------------+
```

* **Client:** Android (Kotlin, Jetpack Compose, Credential Manager API, Firebase Messaging SDK, OkHttp 4).
* **Backend Framework:** Ktor 3.6.1 (Netty Engine, Kotlinx Serialization, Koin DI, Exposed ORM).
* **Database:** Neon PostgreSQL Free Tier (Pooled connection mode via PgBouncer, scale-to-zero support).
* **Authentication:** Firebase Auth with Google Sign-In (RS256 JWT validation on backend).
* **Background Sweeps:** GitHub Actions Cron + Internal Secured Ktor Route (`FOR UPDATE SKIP LOCKED`).
* **Push Notifications:** Firebase Cloud Messaging (FCM HTTP v1 via Firebase Admin SDK).

---

## Stage 1: Firebase Project & Service Account Setup

**Goal:** Establish a single shared trust anchor for client authentication and server-side push notifications.

1. **Create Firebase Project & Register Android App:**
   * In the Firebase Console, create `wishvault-prod` and register the package name (`com.sbdev.project.wishvault`).
   * Generate debug and release SHA-1/SHA-256 fingerprints via `./gradlew signingReport` and add them under **Project Settings → Your Apps** (required for Credential Manager Google Sign-In).
   * Download `google-services.json` and place it in the Android project's `app/` directory.

2. **Enable Google Sign-In Provider:**
   * Navigate to **Authentication → Sign-in method**, enable **Google**, and copy the auto-generated **Web client ID** (`*.apps.googleusercontent.com`).
   * Store this Web Client ID in Android's `BuildConfig` or `strings.xml`.

3. **Generate Backend Service Account Key:**
   * Go to **Project Settings → Service accounts → Generate new private key**.
   * Secure the generated JSON credential file (never commit to Git).
   * Minify and inject this string into the Ktor deployment environment as `FIREBASE_SERVICE_ACCOUNT_JSON`.

---

## Stage 2: Android Client Auth & Push Notification Pipeline

**Goal:** Implement passwordless sign-in, automatic JWT attachment on API calls, and resilient FCM token registration.

### A. Google Sign-In with Credential Manager
*Use Jetpack Credential Manager (`androidx.credentials:credentials` + `com.google.android.libraries.identity.googleid:googleid`) instead of deprecated GoogleSignInClient.*

1. **Build `GoogleAuthManager`:**
   * Construct `GetGoogleIdOption.Builder()` with `.setServerClientId(WEB_CLIENT_ID)` and `.setFilterByAuthorizedAccounts(false)`.
   * Trigger `credentialManager.getCredential(context, request)` inside a coroutine.
   * Extract `idToken` from `GoogleIdTokenCredential.createFrom(credential.data)`.
   * Convert to Firebase credentials using `GoogleAuthProvider.getCredential(idToken, null)` and await `firebaseAuth.signInWithCredential(...)`.

2. **Automate Backend JWT Injection (`OkHttp` Interceptors):**
   * **`FirebaseAuthInterceptor`:** Intercepts outgoing requests to Ktor `/api/v1/*` routes, fetches `firebaseAuth.currentUser?.getIdToken(false)`, and attaches `Authorization: Bearer <token>`.
   * **`TokenRefreshAuthenticator`:** Intercepts `401 Unauthorized` responses, calls `getIdToken(true)` to force token refresh, and retries the failed API call once.

### B. Firebase Cloud Messaging (FCM) Setup
1. **Manifest & Permissions:**
   * Add `firebase-messaging-ktx` via the Firebase BoM.
   * On Android 13+ (API 33+), request `Manifest.permission.POST_NOTIFICATIONS` contextually after the user adds their first item.
   * Create a high-importance notification channel (`price_drops`) at app boot.

2. **Token Lifecycle Sync:**
   * Subclass `FirebaseMessagingService` and override `onNewToken(token: String)`.
   * Enqueue a WorkManager `OneTimeWorkRequest` with `NetworkType.CONNECTED` to execute `POST /api/v1/devices/token`.
   * Trigger a token sync immediately upon successful Google Sign-In to link the FCM token with the Firebase UID.
   * Override `onMessageReceived(message)` to display custom price-drop notifications with deep links (`wishvault://item/{itemId}`).

---

## Stage 3: PostgreSQL Schema & Connection Resilience (Neon)

**Goal:** Model relational data for high-performance reads, append-only price history tracking, and serverless scale-to-zero cold start resilience.

### A. Flyway Migration (`src/main/resources/db/migration/V1__init.sql`)

```sql
-- Core Users Table (Indexed by Firebase UID)
CREATE TABLE users (
    id VARCHAR(128) PRIMARY KEY, -- Firebase UID from JWT 'sub' claim
    email VARCHAR(255) NOT NULL,
    display_name VARCHAR(255),
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Wishlist Items Table
CREATE TABLE wishlist_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(128) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    url TEXT NOT NULL,
    title TEXT NOT NULL,
    image_url TEXT,
    current_price NUMERIC(12,2) NOT NULL,
    target_price NUMERIC(12,2) NOT NULL,
    currency VARCHAR(10) DEFAULT 'INR',
    status VARCHAR(20) DEFAULT 'ACTIVE', -- ACTIVE, TARGET_REACHED, PAUSED
    content_hash VARCHAR(64),
    last_checked_at TIMESTAMPTZ DEFAULT NOW(),
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Time-Series Price History Table (Append-Only)
CREATE TABLE price_history (
    id BIGSERIAL PRIMARY KEY,
    item_id UUID NOT NULL REFERENCES wishlist_items(id) ON DELETE CASCADE,
    price NUMERIC(12,2) NOT NULL,
    recorded_at TIMESTAMPTZ DEFAULT NOW()
);

-- Registered FCM Device Tokens Table
CREATE TABLE fcm_tokens (
    token TEXT PRIMARY KEY,
    user_id VARCHAR(128) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_model VARCHAR(100),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Background Job Idempotency Table
CREATE TABLE job_runs (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    started_at TIMESTAMPTZ DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    items_processed INT DEFAULT 0,
    status VARCHAR(20) NOT NULL -- RUNNING, COMPLETED, FAILED
);

-- Purpose-Built Performance Indexes
CREATE INDEX idx_items_user_created ON wishlist_items (user_id, created_at DESC);
CREATE INDEX idx_items_active_sweep ON wishlist_items (last_checked_at ASC) WHERE status = 'ACTIVE';
CREATE INDEX idx_history_item_time ON price_history (item_id, recorded_at DESC);
CREATE INDEX idx_fcm_user ON fcm_tokens (user_id);
```

### B. HikariCP Connection Tuning for Neon Cold Starts
* Neon scales down to 0 compute units after inactivity. The connection pool must gracefully handle compute wakeups without crashing incoming requests.

```kotlin
val config = HikariConfig().apply {
    jdbcUrl = System.getenv("DATABASE_URL") // Must use Neon -pooler host
    maximumPoolSize = 5                     // Fits within Neon free connection caps
    minimumIdle = 1
    connectionTimeout = 10000               // 10s timeout to survive Neon compute cold starts
    idleTimeout = 300000
    maxLifetime = 1800000
    leakDetectionThreshold = 15000
}
val dataSource = HikariDataSource(config)
Flyway.configure().dataSource(dataSource).load().migrate()
```

---

## Stage 4: Ktor 3.6.1 Backend Architecture & REST APIs

**Goal:** Build a modular, stateless Kotlin backend with strict auth boundaries, clean repositories, and standardized RFC 7807 error responses.

### A. Project Directory Layout
```text
src/main/kotlin/com/sbdev/wishvault/api/
├── Application.kt               # Main entrypoint & server engine initialization
├── config/
│   ├── DatabaseFactory.kt       # HikariCP + Exposed + Flyway setup
│   └── FirebaseAdminInit.kt     # Firebase SDK initialization from JSON secret
├── plugins/
│   ├── Authentication.kt        # Firebase JWT Provider & Principal extraction
│   ├── StatusPages.kt           # RFC 7807 Problem Detail error handling
│   ├── CallLogging.kt           # Request correlation IDs & structured logging
│   └── RateLimit.kt             # Bounded endpoint protection
├── routes/
│   ├── ItemRoutes.kt            # CRUD & pagination routes for items
│   ├── DeviceRoutes.kt          # FCM token registration endpoint
│   ├── InternalJobRoutes.kt     # Cron-triggered sweep trigger endpoint
│   └── HealthRoutes.kt          # Liveness & readiness endpoints
├── service/
│   ├── ItemService.kt           # Domain logic for wishlist items
│   ├── PriceSweepService.kt     # Idempotent batch scraping & delta computation
│   ├── ScraperService.kt        # HTML metadata parser (Jsoup/OpenGraph)
│   └── FcmService.kt            # FCM Multicast push dispatch engine
├── repository/                  # Exposed DAO / SQL mapping layer
└── model/                       # Serialized DTOs & RFC 7807 ProblemDetail contracts
```

### B. Firebase Authentication Plugin & JIT Provisioning
```kotlin
fun AuthenticationConfig.configureFirebaseJwt() {
    register(FirebaseAuthenticationProvider("firebase-jwt"))
}

class FirebaseUserPrincipal(
    val uid: String,
    val email: String,
    val name: String?
) : Principal

// Interceptor logic inside custom provider:
val authHeader = call.request.headers["Authorization"]
if (authHeader != null && authHeader.startsWith("Bearer ")) {
    val token = authHeader.removePrefix("Bearer ")
    val decodedToken = FirebaseAuth.getInstance().verifyIdToken(token)
    val principal = FirebaseUserPrincipal(
        uid = decodedToken.uid,
        email = decodedToken.email ?: "",
        name = decodedToken.name
    )
    // Just-In-Time (JIT) idempotent user upsert into DB
    userRepository.upsertUser(principal)
    context.principal(principal)
}
```

### C. REST API Contract Specifications (`/api/v1`)

| Method | Path | Auth Required | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/devices/token` | Bearer Token | Upsert FCM token for current user |
| `GET` | `/api/v1/items?cursor={ts}&limit=20` | Bearer Token | Paginated wishlist feed for user |
| `POST` | `/api/v1/items` | Bearer Token | Add new URL (supports client-parsed metadata fallback) |
| `PATCH` | `/api/v1/items/{id}` | Bearer Token | Update `target_price` or `status` |
| `GET` | `/api/v1/items/{id}/history` | Bearer Token | Fetch time-series price points for Compose charts |
| `DELETE`| `/api/v1/items/{id}` | Bearer Token | Delete wishlist item (scoped to owner) |
| `POST` | `/internal/jobs/price-sweep` | Secret Header | Idempotent background job runner |
| `GET` | `/health/live` | None | Liveness check (returns `200 OK`) |
| `GET` | `/health/ready` | None | Readiness check (executes `SELECT 1` on DB) |

---

## Stage 5: Cron Jobs, Price-Sweep Worker & FCM Fan-Out

**Goal:** Execute background price checks safely, idempotently, and politely on a $0 budget.

### A. GitHub Actions Cron Workflow (`.github/workflows/sweep.yml`)
```yaml
name: Scheduled Price Sweep
on:
  schedule:
    - cron: '0 */8 * * *' # Every 8 hours
  workflow_dispatch:

jobs:
  trigger-sweep:
    runs-on: ubuntu-latest
    steps:
      - name: Trigger Ktor Internal Sweep Endpoint
        run: |
          IDEM_KEY="sweep-${{ github.run_id }}-${{ github.run_attempt }}"
          curl -X POST "${{ secrets.API_BASE_URL }}/internal/jobs/price-sweep" \
            -H "X-Cron-Secret: ${{ secrets.CRON_SECRET }}" \
            -H "Idempotency-Key: ${IDEM_KEY}" \
            --fail --retry 2 --max-time 60
```

### B. Idempotent & Lock-Safe Sweep Implementation Logic

1. **Idempotency Gate:** Insert `(idempotency_key, status='RUNNING')` into `job_runs`. If duplicate key exists and status is `COMPLETED`, exit immediately with `200 OK`.
2. **Safe Concurrent Batch Claiming:**
   ```sql
   SELECT * FROM wishlist_items 
   WHERE status = 'ACTIVE' AND last_checked_at < NOW() - INTERVAL '6 hours'
   ORDER BY last_checked_at ASC 
   LIMIT 25 
   FOR UPDATE SKIP LOCKED;
   ```
3. **Polite Web Scraping Routine:**
   * Run claimed items through a Kotlin Coroutine `Semaphore(permits = 3)`.
   * Apply a random delay (`1.5s` – `4.0s`) between scraping HTTP requests.
   * Rotate standard browser `User-Agent` headers.
4. **Delta Recording & FCM Dispatch:**
   * If `scrapedPrice != current_price`:
     * Insert new price entry into `price_history`.
     * Update `wishlist_items.current_price` and `last_checked_at`.
   * If `scrapedPrice <= target_price`:
     * Query active `fcm_tokens` for the item's `user_id`.
     * Construct FCM `MulticastMessage` with price reduction details and target deep link.
     * Execute `FirebaseMessaging.getInstance().sendEachForMulticastAsync(msg)`.
     * Clean up any tokens returning `MessagingErrorCode.UNREGISTERED`.

---

## Stage 6: Containerization, Deployment & Portfolio Documentation

### A. Multi-Stage Container Packaging (`Dockerfile`)
```dockerfile
# Stage 1: Build Fat JAR
FROM gradle:8.6-jdk21 AS builder
WORKDIR /app
COPY --chown=gradle:gradle . .
RUN ./gradlew shadowJar --no-daemon

# Stage 2: Minimal Execution Runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/build/libs/wishvault-all.jar app.jar

EXPOSE 8080
# JVM flags optimized for 512MB RAM free-tier limits
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-Xmx256m", "-jar", "app.jar"]
```

### B. Architectural Markdown Documentation (`ARCHITECTURE.md`)
Create an `ARCHITECTURE.md` file in the root of the repository documenting:
* Complete system design diagram.
* Comprehensive ERD with table relationships and indexing strategies.
* Sequence diagram tracing user authentication from Android Credential Manager to Neon database JIT provisioning.
* Detailed failure modes and mitigation strategies (e.g., scale-to-zero latency mitigation, anti-scraping fallback strategy, idempotent job retries).