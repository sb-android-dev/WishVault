# WishVault — App Revamp & Price Drop Tracking Roadmap

**Project:** WishVault (Revamp of `MyWishlist`)  
**Stack:** Kotlin, Jetpack Compose, Material 3 (Green Palette), Room, Coroutines/Flow, WorkManager · Backend: Ktor 3.6.1, Neon PostgreSQL (Exposed, Flyway), Firebase Auth (Google Sign-In) & FCM, GitHub Actions cron  
**Architecture:** Offline-First Clean Architecture (Room as Single Source of Truth) syncing with a stateless REST backend  
**Backend design:** `wishvault_backend_system_design_implementation_plan.md`

---

## Overall Progress Tracker

| Phase | Focus Area | Status | Progress |
| :--- | :--- | :--- | :--- |
| **Phase 1** | Foundation, Rebranding & Room v2 Schema | Done | `8 / 8` |
| **Phase 2** | Stitch Green UI & Hybrid Link Extractor | Done | `9 / 9` |
| **Phase 3** | Backend Foundation (Ktor + Neon PostgreSQL) | Completed | `8 / 8` |
| **Phase 4** | Android ↔ Backend Integration (Auth, Sync & Push) | In Progress | `8 / 9` |
| **Phase 5** | Price Monitoring & Push Alerts (checks on phones) | Done | `7 / 7` |
| **Phase 6** | Hardening, Testing & Play Store Release | Done | `8 / 8` |

---

## Phase 1: Foundation, Rebranding & Offline-First Data Layer
*Establish the WishVault identity, Stitch Material 3 green theme, and updated Room schema before integrating cloud sync.*

### 1.1 Rebranding & Visual Identity
- [x] **1.1.1** Update `app_name` to `WishVault` in `strings.xml` and update Stitch project references.
- [x] **1.1.2** Migrate Stitch's Material 3 Green color tokens into `Color.kt` and `Theme.kt` (Light & Dark schemes) with proper status/navigation bar edge-to-edge styling.

### 1.2 Local Database (Room v2) & Domain Layer
- [x] **1.2.1** Create URL normalizer utility (strips tracking parameters like `utm_*`, `ref`, `tag` and canonicalizes Amazon/Flipkart URLs) + SHA-256 `productHash` generator.
- [x] **1.2.2** Update `WishEntity` to include `productHash`, `normalizedUrl`, `initialPrice`, `currentPrice`, `previousPrice`, `targetPrice`, `currency`, `hasUnreadDrop`, `isAlertDismissed`, `lastCheckedAt`, and `syncStatus`.
- [x] **1.2.3** Create `PriceHistoryEntity` (`id`, `wishId`, `price`, `recordedAt`) to store historical price points for charts/timelines.
- [x] **1.2.4** Write and verify Room `Migration(6, 7)` so existing `MyWishlist` items migrate cleanly without data loss.
- [x] **1.2.5** Refactor `WishRepository` so Compose UI observes `Flow<List<WishItem>>` directly from Room as the Single Source of Truth.
- [x] **1.2.6** **Short-link resolution:** resolve shortened links (`amzn.to`, `amzn.in/d/…`, `a.co`, `dl.flipkart.com/s/…`, `fkrt.it`, `bit.ly`, …) by following HTTP redirects (manual hops, stop as soon as the normalizer recognizes a product; `og:url` fallback for JS redirects), then store the resolved `normalizedUrl` + `productHash`. Runs in the background on add/share; offline or failed resolutions are retried by a network-constrained `WorkManager` job, which also backfills existing short-link items after the migration.

---

## Phase 2: Stitch Green UI & Hybrid URL Metadata Extraction
*Build the revamped Compose screens and enable one-tap wish saving from external shopping apps.*

### 2.1 Core Compose Screens
- [x] **2.1.1** **Home / Vault Screen:** Implement top **Price Drop Alert Card** carousel/banner (`hasUnreadDrop && !isAlertDismissed`) with quick dismiss and "View Deal" actions.
- [x] **2.1.2** **Wishlist Grid/List & Filters:** Build wish item cards displaying product image, store badge, current price, strikethrough previous price, percentage drop pill (`-18%`), and category/store filter chips.
- [x] **2.1.3** **Wish Detail & Price History Sheet:** Show full product details, price history sparkline/timeline, editable **Target Price** alert threshold, and external "Buy Now" browser intent.
- [x] **2.1.4** **Add / Edit Wish Flow:** Build bottom sheet/screen supporting manual entry, clipboard URL auto-detection, and live metadata preview loading state.

### 2.2 Share Sheet & Hybrid Metadata Extractor
- [x] **2.2.1** Register `ACTION_SEND` (`text/plain`) intent filter in `AndroidManifest.xml` so users can share links directly from Amazon, Flipkart, Myntra, and Chrome into **WishVault**.
- [x] **2.2.2** **Tier 1 Extractor (HTTP):** Implement OkHttp + Jsoup parser to extract `Schema.org JSON-LD` (`@type: "Product"`) and `Open Graph` (`og:title`, `og:image`, `product:price:amount`) metadata.
- [x] **2.2.3** **Tier 2 Extractor (Headless WebView):** Build off-screen `WebView` extractor with site-specific JS DOM scripts for `amazon.*` and `flipkart.com` when Tier 1 is blocked or lacks price data.
- [x] **2.2.4** Cache extracted product images cleanly with Coil and add graceful fallback placeholders when an image URL fails.
- [x] **2.2.5** Add a temporary `WorkManager` periodic worker stub to test end-to-end Price Drop Alert Card rendering locally before backend deployment.

---

## Phase 3: Backend Foundation (Ktor + Neon PostgreSQL)
*Stand up a stateless Kotlin backend with a relational database, Firebase-verified auth, and the REST API the app will sync against. Detailed design: `wishvault_backend_system_design_implementation_plan.md` (Stages 1, 3, 4 & 6A).*

> **Decisions baked into this phase** (change here if needed):
> - The backend lives in this repository as a separate Gradle project under `backend/` (own build, not a module of the Android app), so API and client changes land together.
> - Firebase is used **only** for Auth (Google Sign-In) and FCM; data lives in Neon PostgreSQL.
> - The Firebase Android app is registered with `applicationId` `com.sbdev.project.wishvault` (renamed from `com.sbdev.example.mywishlist` before Phase 3; the new ID installs as a separate app, so existing data moves over via backup export/import).
> - The app stays **offline-first**: Room remains the source of truth for the UI and works without a network. **Sign-in is required** (changed in Phase 4 at the user's request): a Sign In screen gates the app, and the Firebase session persists offline, so after the first sign-in the app works signed-in offline. Sign-in enables cloud backup, multi-device sync, and server price alerts.

### 3.1 Firebase Project & Backend Skeleton
- [x] **3.1.1** **Firebase setup:** create the project, register the Android app, add debug & release SHA-1/SHA-256 fingerprints (`./gradlew signingReport`), add `google-services.json`, enable the **Google** sign-in provider, and use the Web client ID (the Google Services plugin generates it as `R.string.default_web_client_id`). Generate a service-account key for the backend (never committed; injected as `FIREBASE_SERVICE_ACCOUNT_JSON`).
- [x] **3.1.2** **Ktor 3.6.1 skeleton** in `backend/`: Netty, kotlinx.serialization, Koin, env-based config, the package layout from the design doc, RFC 7807 `ProblemDetail` errors (`StatusPages`), request correlation IDs (`CallLogging`), and `/health/live` + `/health/ready` (`SELECT 1`).
- [x] **3.1.3** **Neon PostgreSQL + Flyway:** HikariCP tuned for scale-to-zero cold starts (pooler host, pool of 5, 10 s connect timeout), Exposed table mappings (repositories arrive with the API in 3.2), and the `V1__init.sql` schema from the design doc, adapted for offline-first sync:
  - `wishlist_items.id` is a **client-generated UUID** (items are created offline); add `list_id`, `name`, `note`, `category`, `priority`, `is_purchased`, `purchased_at`, `target_date`, `normalized_url`, `product_hash`, `previous_price`, `updated_at`, and `deleted_at` (tombstones so deletes sync).
  - `current_price` and `target_price` are **nullable** (the app allows items without them).
  - New `wishlists` table (the app supports multiple lists) and a per-user categories table.
  - A server-assigned `change_seq` (sequence + trigger on every write) is the sync cursor, indexed `(user_id, change_seq)`; device clocks only drive last-write-wins via `updated_at`. `product_hash` is indexed for sweep de-duplication.

### 3.2 Authentication & REST API (`/api/v1`)
- [x] **3.2.1** **Firebase JWT auth provider:** verify `Authorization: Bearer <ID token>` (RS256) with the Firebase Admin SDK, expose `FirebaseUserPrincipal(uid, email, name)`, and idempotently upsert the user on first request (JIT provisioning, cached in memory and written at most hourly unless details change). `401` for missing/invalid tokens, `503` when Google's keys are unreachable; `GET /api/v1/me` returns the profile.
- [x] **3.2.2** **Items & lists API**, always scoped to the caller:
  - `PUT /items/{id}` idempotent upsert (client UUID, last-write-wins on `updated_at`), `DELETE /items/{id}` (soft delete), the same for `/lists/{id}` and `/categories/{id}`.
  - `GET /changes?since={cursor}` returns everything changed after the cursor (items, lists, categories, tombstones) plus the next cursor — the delta feed for sync.
  - `GET /items/{id}/history` price points for charts.
- [x] **3.2.3** **Device & account API:** `POST /devices/token` (upsert FCM token + device model), `DELETE /devices/token` (sign-out), `DELETE /me` (delete the account and all its data — required by Play for apps with accounts).
- [x] **3.2.4** **Protection & tests:** rate limiting on public routes, request-size limits, and backend tests (Ktor `testApplication`, repositories against a real PostgreSQL via Testcontainers or embedded Postgres) covering auth, owner scoping, upsert conflicts, and the change feed.

### 3.3 Packaging & Deployment
- [x] **3.3.1** **Containerize & deploy:** multi-stage `Dockerfile` (fat JAR on a non-root `eclipse-temurin:21-jre-alpine`, serial GC, heap at 60% of RAM), GitHub Actions tests every backend change and publishes images to GHCR (`:<commit>`, `:<branch>`, `:latest` on master). Hosted on **Render** (Free, Singapore, next to Neon) at `https://wishvault-api.onrender.com`; master pushes deploy through the Render deploy hook and wait for `/health/live` to report the commit. Koyeb was dropped (its free instance can't run in Singapore); Fly.io is the fallback if Render's sleep/wake proves too slow.

---

## Phase 4: Android ↔ Backend Integration (Auth, Sync & Push)
*Connect the app to the backend: optional Google Sign-In, authenticated API calls, two-way Room ↔ server sync, and push notifications. Design doc Stage 2.*

### 4.1 Sign-In & API Client
- [x] **4.1.1** **Google Sign-In with Credential Manager:** a Sign In screen (only a "Sign in with Google" button) shown while signed out; `GetSignInWithGoogleOption` (server client ID = generated `default_web_client_id`) → `GoogleIdTokenCredential` → `GoogleAuthProvider.getCredential` → `signInWithCredential`. An auth gate in `MainActivity` swaps in the app (dashboard) on sign-in and back on sign-out; shares and notification taps received while signed out run after sign-in. Settings has an **Account** section (Google name, email, photo) and **Sign out** (with confirmation), which clears the Firebase session and Credential Manager state so another account can sign in. Until sync exists, sign-out keeps the local wishlist (it belongs to the device, not an account).
- [x] **4.1.2** **Authenticated API client:** `WishVaultApi`, a thin typed client on OkHttp + kotlinx.serialization (no Retrofit), with DTOs mirroring the backend. `API_BASE_URL` in `BuildConfig` (release: Render; debug: Render unless `-PwishvaultApiBaseUrl=https://…`). `FirebaseAuthInterceptor` attaches `getIdToken(false)`; `TokenRefreshAuthenticator` retries a `401` once with `getIdToken(true)`. Calls return `ApiResult`; RFC 7807 errors map to `ApiError` (NotSignedIn, Network, Unauthorized, NotFound, Rejected, RateLimited with `Retry-After`, Server, Unexpected) with `isRetryable` for the sync worker. Timeouts allow for Render waking from sleep (~1 min). MockWebServer tests.

### 4.2 Two-Way Sync
- [x] **4.2.1** **Room `Migration(7, 8)`:** lists, categories and items get a random `uuid` (their server ID, generated for existing rows, unique index); lists and categories also get `updated_at` / `sync_status` (categories `created_at`), so all three use `sync_status = PENDING` + `updated_at` as the "needs upload" markers. Deletes stay hard deletes locally and are recorded in a new `pending_deletions` table (type, uuid, `deleted_at`) until uploaded as tombstones, so no query has to skip deleted rows; deleting a list records its items too. New `sync_state` table holds the `/changes` cursor and the account UID. Undo of a delete restores under a new uuid. Verified by `Migration7To8Test`, the 5→8 chain, `RepositoryTest` and `RealDataMigrationTest` on a copy of the phone's real database. *Left for 4.2.3:* seeded default categories/list get random IDs per device (merge by name on first sign-in), and a backup restore re-creates everything under new IDs without deleting the old server copies.
- [x] **4.2.2** **Sync engine (`SyncEngine` + `SyncWorker`):** pushes pending lists, then categories, then items (the server needs an item's list and category first), then `pending_deletions`; a row is marked `SYNCED` only if it wasn't edited during its upload; a row the server rejects (422) is logged and skipped so it can't block the rest. Then pulls `/changes?since=` page by page, applying each page and the new cursor in one transaction. Last-write-wins on `updated_at` (pending local edits/deletes newer than the server version are kept). Local photos and the alert flags stay on the phone; the phone's default list is re-uploaded rather than deleted if another device deletes it. The first sync ties local data to the signed-in UID; another account syncs nothing until 4.2.3. Triggers: local edits (2 s debounce on the newest pending change), app start and sign-in, every 6 h; all network-constrained WorkManager jobs. Verified by `SyncEngineTest` (15 tests against a fake server with the backend's rules), `SyncMappersTest`, and a real device sync against Render (14 rows up, all `SYNCED`), which also covers the deferred 4.1.2 end-to-end check.
- [x] **4.2.3** **First sign-in merge & sign-out:** on the first sync for an account, local rows that match the account take its server IDs instead of being uploaded as duplicates (lists and categories by name, the account's version wins; items by `product_hash`, or by name in the same list when they have no link, newer edit wins). Items downloaded for the first time get their full price history from `/items/{id}/history`. **Per-account data:** sign-out uploads pending changes first (progress dialog; if some can't be uploaded it says how many and offers "Sign out anyway"), then signs out and clears the database, local photos and reminders back to fresh defaults. If another account's data is found at sync time (interrupted sign-out) it is cleared first. Until 4.2.4, the sign-out dialog warns that photos added in the app will be removed. **Backup restore** replaces the account's data everywhere: the replaced rows are queued as server deletions and the backup's rows uploaded as new.
- [ ] **4.2.4** **Photo cloud storage:** only photos the user picks from the gallery or takes with the camera (local `file://` images) are uploaded; images loaded from a product URL are never uploaded (their https link already syncs). Uploads are compressed first (downscaled, JPEG/WebP), run in the background on a network connection, and replace the item's local image URI with the cloud https URL so it syncs to other devices; deleting the item (or replacing its photo) deletes the cloud copy. Storage provider: *to be decided* (Firebase Storage needs the Blaze plan; alternatives via backend-signed URLs: Cloudflare R2, Supabase Storage, Cloudinary). Until done, 4.2.3 sign-out warns that in-app photos are removed; afterwards sign-out uploads photos first.

### 4.3 Push Notifications
- [x] **4.3.1** **FCM token lifecycle:** Firebase Messaging SDK; `WishVaultMessagingService.onNewToken()` and every sign-in/app start enqueue `PushTokenWorker` (network-constrained, retries), which calls `POST /devices/token` with the device model. The last registered (token, account) pair is kept in DataStore so unchanged tokens aren't re-sent. On sign-out, while still signed in, `DELETE /devices/token` (best effort, 15 s cap), then `FirebaseMessaging.deleteToken()` so the old token stops working even if the server couldn't be reached. Verified by `PushRegistrationTest` and on a device (token registered with the live backend). *Note for the backend sender (later phase):* prune tokens FCM reports as unregistered.
- [x] **4.3.2** **Price-drop push handling:** FCM **data** messages (`type=price_drop`, `uid`, `itemId` = server uuid, `newPrice`, optional `oldPrice`/`currency`, `checkedAt` epoch ms; contract documented in `PriceDropMessage`, for the backend sender). `onMessageReceived()` (works with the app closed) saves the drop into Room: `currentPrice`, `previousPrice`, `hasUnreadDrop = true`, alert un-dismissed, `lastCheckedAt`, a `PriceHistoryEntity` point; sync status and `updated_at` are left alone since the server already has the price. Repeated/stale pushes, rises, purchased or unknown items and other accounts' alerts are ignored. Notification on a high-importance `price_drops` channel with the item picture, old → new price and % off; tapping opens the item (existing `ACTION_OPEN_ITEM` intent). Verified by `PriceDropMessageTest`, `PriceDropHandlerTest` and two real FCM pushes to the device (app running and app closed).
- [x] **4.3.3** **Contextual `POST_NOTIFICATIONS` prompt** (Android 13+) right after saving the first wish or when setting a target price, with a short rationale; respect "don't ask again".

---

## Phase 5: Server-Side Price Monitoring (Cron, Sweep & FCM Fan-Out)
*Check prices on a schedule while the app is closed, politely and idempotently, and push alerts for drops. Design doc Stage 5.*

- [x] **5.1** **Shared parsing module:** move the pure Tier 1 code (`ProductUrlNormalizer`, `ProductPageParser`, `PriceParser`, price-drop rules) into a plain Kotlin/JVM module used by both the app and `backend/`, so both sides parse pages and compare prices identically (one test suite).
- [x] **5.2** **Cron trigger:** `.github/workflows/sweep.yml` once a day for now (one cron line to change for a shorter interval; + manual dispatch) calling `POST /internal/jobs/price-sweep` with `X-Cron-Secret` and an `Idempotency-Key` per run attempt. The endpoint accepts quickly (`202 Accepted`) and runs the sweep in the background, so a cold start or a long sweep never trips the cron's timeout.
- [x] **5.3** **Idempotent, lock-safe sweep:** `job_runs` idempotency gate (a repeated key that is `RUNNING`/`COMPLETED` exits); claim batches with `FOR UPDATE SKIP LOCKED` (active, unpurchased items not checked for `PRICE_RECHECK_HOURS`, default 20 h to fit the daily sweep, 25 at a time); fetch each **product** once per sweep (group by `product_hash`) and fan the result out to every item tracking it.
- [x] **5.4** **Polite scraper:** coroutine `Semaphore(3)`, random 1.5–4 s delay between requests, rotating browser User-Agents, per-store backoff after bot checks, and a per-item failure counter so blocked or dead links are retried less often instead of every sweep.
- [x] **5.5** **Delta recording & FCM fan-out:** when the price changes, append `price_history` and update `current_price` / `previous_price` / `last_checked_at`; on a drop (below the previous price or at/below the target) send an FCM multicast (data-only, high priority, in the app's `PriceDropMessage` format, so the app saves the drop and builds the notification even when closed) to the user's tokens, notify only once per new price, and delete tokens that return `UNREGISTERED`.
- [x] **5.6** **On-device checker as fallback:** keep `PriceCheckWorker` (Tier 1 + Tier 2 WebView) for items the server reports as blocked; prices it finds are uploaded so the server's history stays complete. Remove the debug-only "Simulate a price drop" tooling once push alerts are verified end to end.
- [x] **5.7** **Phones check, the server shares:** Flipkart (HTTP 429) and Amazon (bot-check page) refuse the server's data-centre IP, so the scheduled server sweep is off (`workflow_dispatch` only) and every price check runs on the phone. Each phone checks once a day at its own minute between 07:00 and 10:00 local time; only the items `GET /prices/due` returns (products nobody read in 20 h), so an account signed in on several phones doesn't check a product twice a day. Page-read prices (checks, and the link preview's price when kept; typed prices stay private) are queued in Room (v10) and uploaded by sync to `POST /prices/observations`; the server keeps the latest price per product (`product_prices`, V6), applies it to every user tracking that product and pushes drops. Politeness: 4–10 s random pauses, at most 20 pages a run and 8 per shop, a shop is skipped after 2 failures in a row. A "Check prices" menu item checks everything, at most once per 12 h per account (`POST /prices/manual-check`). Signed out, the phone runs no checks at all (daily and one-off work are cancelled). The menu shows the account's last check from any of its phones, "Last checked … · Auto/Manual" (`POST /prices/checks`, `GET /prices/status`, V7), and "Again at …" while the 12 h run. The debug "Simulate a price drop" tool is removed. **State:** merged to `master` and deployed (V6–V8); all live checks passed on real phones.
  - **Resolved — button allowed twice:** the 12:38 PM run came from Settings → Developer → "Check prices now", which skips the server slot, so the menu press at 12:39 PM was rightly granted ("Again at 12:39 AM"). Fixed: the Developer run still checks prices and uploads them, but is no longer recorded as the last check ("Manual").
  - **Developer tools for selected accounts only:** Settings → Developer is no longer tied to debug builds; it shows only for accounts with `users.developer = TRUE` (V8, default false, set by hand in Neon), which `GET /me` reports. Merged to `master`.
  - **Live checks passed:** a drop read on one account's phone is pushed to another account tracking the same product; "Check prices" is refused on a second press and on a second phone; the morning run shows "· Auto"; Developer shows only for marked accounts.

---

## Phase 6: Hardening, Testing & Play Store Launch Prep
*Verify edge cases, test reliability, document the architecture, and prepare the production release.*

- [x] **6.1** Handle edge cases: out-of-stock product states, multi-currency formatting (`₹`, `$`, `€`), dead/404 product links, HTML selector changes, and sync conflicts (same item edited on two devices).
  - **Currencies:** every item shows its own currency; totals are grouped by currency ("₹12,500 + $40", no exchange rates) on Home, lists, Stats, the widget and share text. Editor currency picker, a Currency column in the CSV export, and the parser knows US$/CA$/A$/S$/AED (a bare "$" stays unknown).
  - **Store page changes:** saved Amazon / Flipkart / Shopify / meta-only page fixtures test the parser (they caught "89,90" read as 8990). One misread guard for phone and server (`PriceCheckRules.isPlausible`, under 10% of the current price is ignored); a run logs a shop whose pages (3+) load without prices; the backend README has a "parse health" SQL query.
  - **Out of stock and dead links:** availability from store markers, JSON-LD, microdata and meta tags; a sold-out page's stale price is ignored. 404/410 or a redirect to a home/search page is a dead link, confirmed by a second reading at least 20 h later → "Link broken" (edit the link) and no more checks until the link changes. "Out of stock" badge; back in stock is pushed to everyone tracking the product (`back_in_stock` FCM). Room v11, backend V9.
  - **Sync conflicts:** price fields (current, initial, previous price) have their own edit time (`price_updated_at`); each group is won by its own timestamp, on the server and in the app's merge. A price check no longer beats an offline rename, and a late offline edit no longer rolls back a newer price. Backend V10.
  - **State:** merged to `develop` (PR #27, as `f34aa48`). All tests pass (backend 160, app and parser unit tests, 73 on the Motorola incl. `Migration10To11Test`); the live database migrated to v11 intact. Live checks: currencies and out-of-stock verified with real products; dead links and sync conflicts not yet seen live; fix if issues show up.
- [x] **6.2** Fill test gaps: sync engine (push/pull, conflicts, tombstones, first-sign-in merge), `Migration(7, 8)`, FCM payload handling, and backend sweep idempotency / `SKIP LOCKED` behaviour under concurrent runs.
  - Most of this was already covered by earlier phases (23 sync engine tests, account merge, `Migration7To8Test`, price-drop pushes, sweep run keys and `SKIP LOCKED`); the gaps were filled:
  - **Back-in-stock push** (`BackInStockHandlerTest`, 6): marks in stock and notifies; repeated / reporting-phone / unknown / bought / other-account pushes aren't shown.
  - **First sign-in merge** (`AccountTest`, +4): an account item deleted earlier isn't taken over; name matching only without a link and in the same list; two copies of one product take over one account item; the account's newer version wins.
  - **Sync** (`SyncEngineTest`, +2): a pull that fails midway resumes from the last applied page; pulling the same page again changes nothing.
  - **Migrations:** a pre-sync v7 database upgrades straight to the current version (`WishlistDatabase.CURRENT_VERSION`).
  - **Backend** (`PriceObservationTest`): two phones reporting the same product at once apply it once (one history point, one push per user); the exact `back_in_stock` payload.
  - **Bugs found and fixed:** a late back-in-stock push no longer overrides a newer out-of-stock reading on the phone; items from a pull that failed on a later page now get their price history (downloaded per page).
  - **State:** merged to `develop` (PR #27, with 6.1). Backend 161 tests, app unit tests, and 86 on-device tests on the Motorola all pass.
- [x] **6.3** Write Compose UI tests covering the **Price Drop Alert Card** states (visible, dismissed, empty vault) and the sign-in / signed-out Settings states.
  - **UI tests** (23, on the device): Price Drop Alert Card (one card, other currency, carousel, View deal, dismissing one / the last, none without a drop); Home (empty vault, loading, drop alerted, dismissed drop listed without an alert); Settings (account signed in, no Account section signed out, Developer tools only for developer accounts, sign-out steps); Sign-in screen (sign-in, no double attempt, error). Settings split into a stateless `SettingsScreen` + `SettingsRoot` to make it testable.
  - **Bug found and fixed:** on an Amazon product with no featured offer ("3 options from ₹260") the Tier 2 WebView fell back to the largest price on the page, a sponsored product's (₹199, then ₹404). On Amazon only the store's own price block counts now; the script reports when the buy box has rendered, so Tier 2 stops waiting (5.5 s instead of 21 s). Regression fixture `amazon-no-featured-offer.html`.
  - **minSdk 26 (Android 8.0):** `java.time` needs API 26 (58 lint errors at minSdk 24); the Android 7 fallbacks were removed. Lint: 0 errors.
  - **State:** merged to `master` (PR #29 → #30). 109 on-device tests on the Motorola pass.
- [x] **6.4** Audit and verify R8 / ProGuard keep rules for Room, kotlinx.serialization, Retrofit/OkHttp, Firebase, and Credential Manager; confirm the Tier 2 WebView still works in a minified release build.
  - Every library in use ships its own consumer rules (Room, kotlinx.serialization, OkHttp, Firebase, Credential Manager, googleid, Hilt, WorkManager, Glance, DataStore, Coil, Jsoup, Navigation); no reflection of our own (no Retrofit/Gson/Moshi) and Tier 2 uses `evaluateJavascript` only, so no new rules; R8 reports no missing classes. `proguard-rules.pro` documents the audit and keeps line numbers for Play Console stack traces. Release APK 4.6 MB.
  - **Verified on the Motorola** with the minified build (debug-signed to keep data): Home, sync, FCM token, Hilt workers, "Check prices" with Tier 2 reading the Amazon page. Credential Manager sign-in not run live (its provider class is kept by name).
  - **State:** merged to `master` (PR #29 → #30).
- [x] **6.5** **`ARCHITECTURE.md`:** system diagram, ERD with indexing strategy, sequence diagram from Credential Manager sign-in to JIT user provisioning, sync protocol, and failure modes with mitigations (Neon cold starts, anti-scraping fallback, idempotent job retries).
  - `ARCHITECTURE.md` (Mermaid diagrams, rendered by GitHub): system diagram and parts table; server ERD with design choices and an indexing table; Room v11 tables; sequence diagrams for sign-in → JIT provisioning, the sync protocol (push, then pull by `change_seq`) and price checks; failure-mode tables (hosting and database, auth and push, anti-scraping, sync, idempotent job retries).
  - Root `README.md`: what the app is, features, and how to use it as a user, Android developer (incl. registering the debug SHA-1 in Firebase for sign-in), backend developer, when fixing a shop's parsing, and for release builds.
  - **State:** merged to `master`.
- [x] **6.6** **Privacy & Play compliance:** privacy policy (account email, wishlist data, device tokens), Play **Data safety** form, and in-app **Delete account** (calls `DELETE /me`).
  - **Pages (backend, public):** `/privacy` (what the app and server handle: Google name, email and account ID, wishlist data, anonymous price readings, push token and phone model; no ads, analytics or data sales) and `/delete-account` (in-app steps, email request without the app, what is deleted and kept). Contact address from `CONTACT_EMAIL` on Render (placeholder until set).
  - **App:** Settings → Account → **Delete account** (confirm with a backup hint; no cancel while the server deletes; then signs out and clears the phone; a failure changes nothing and says if offline, with Try again). Settings → About → **Privacy policy**.
  - **Play Console answers:** `docs/play-console-data-safety.md` (privacy policy URL, app access, ads, Data safety types and purposes, account deletion, target audience 13+).
  - **Other phones of a deleted account:** a deleted account's ID token stays valid for up to an hour, so a second phone could re-create the user. The server keeps the deleted UID for 7 days (V11 `deleted_accounts`) and answers with `410 Gone`; the app (`AccountDeletionWatcher`) then signs that phone out and clears it. Re-signing in gets a new UID.
  - **Render:** the service's Image URL was pinned to an old commit, so saving `CONTACT_EMAIL` redeployed a 25 Nov build; now `:latest` (noted in `backend/README.md`).
  - **State:** merged to `master` and deployed (`e56696e`, V11 applied, both pages live with the contact email). Tests: backend 168, `AccountTest` 13 and 28 UI tests on the Motorola. **To do:** test Delete account live with a spare Google account (two phones: the other one should drop to sign-in).
- [x] **6.7** Prepare Play Store listing assets under **`WishVault: Price Drop Tracker`** (feature graphic, green M3 UI screenshots, privacy policy URL).
  - **Done:** listing text in `docs/play-listing.md` (name 29/30, short 76/80, full 2,034/4,000, first release notes; category App → Shopping, tags from Play's list), filled in Play Console with the Data safety and App content answers from `docs/play-console-data-safety.md` (photos not collected, Advertising ID: No). 512 px icon, feature graphic and phone screenshots uploaded by the user. The manifest removes `AD_ID`; the launcher icon has a monochrome layer.
  - **Version:** reset to `versionCode 1` / `1.0.0` for publishing as a new app. The Motorola still has versionCode 9, so the next device install needs an uninstall (back up first).
  - **State:** committed on `docs/play-listing` (`eb3d827`), not yet pushed.
- [x] **6.8** Build signed release `.aab` and roll out to Google Play Internal Testing track.
  - **Done (2026-12-11):** signed `.aab` (versionCode 1, `1.0.0`) built and uploaded by the user; passed review and published on Google Play.
  - **Follow-ups:** make sure the Play app-signing key's SHA-1/SHA-256 is in Firebase (Google sign-in in the Play build); keep the App access review account working (2-Step Verification off); push and merge `docs/play-listing` so `master` matches the published build.
