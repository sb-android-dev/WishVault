# WishVault architecture

WishVault is an offline-first Android wishlist that tracks product prices. The phone holds the
user's data in Room and works without a network; a small Kotlin backend keeps an account's data in
sync across devices, and shares price readings between everyone tracking the same product.

- **App** (`app/`): Kotlin, Jetpack Compose (Material 3), Hilt, Room, WorkManager, OkHttp,
  kotlinx.serialization. Android 8.0+ (`minSdk 26`).
- **Shared parsing** (`product-parsing/`): plain Kotlin/JVM module used by the app and the
  backend: URL normalisation and product hashes, page parsing, price rules.
- **Backend** (`backend/`): Ktor 3 on Netty, Exposed, Flyway, HikariCP, Firebase Admin SDK.
  Details of every endpoint: [`backend/README.md`](backend/README.md).

Contents: [System](#system) · [Data model](#data-model) · [Sign-in](#sign-in-and-jit-user-provisioning) ·
[Sync protocol](#sync-protocol) · [Price checks](#price-checks) · [Failure modes](#failure-modes-and-mitigations)

---

## System

```mermaid
flowchart LR
    subgraph Phone["Android phone"]
        UI["Compose UI<br/>+ ViewModels"]
        Room[("Room<br/>source of truth")]
        Work["WorkManager<br/>Sync · PriceCheck · PushToken · LinkResolution"]
        Tier1["Tier 1: OkHttp + Jsoup"]
        Tier2["Tier 2: off-screen WebView<br/>+ product_extract.js"]
        FCMsvc["WishVaultMessagingService"]
        UI <--> Room
        Work <--> Room
        Work --> Tier1
        Work --> Tier2
        FCMsvc --> Room
    end

    Shops["Shops<br/>Amazon, Flipkart, others"]
    Firebase["Firebase<br/>Auth + Cloud Messaging"]

    subgraph Cloud["Cloud (Singapore)"]
        API["Ktor API<br/>Render, Docker"]
        DB[("Neon PostgreSQL<br/>pooled endpoint")]
        API <--> DB
    end

    GH["GitHub Actions<br/>CI, image, deploy,<br/>manual sweep"]

    Tier1 -- "product pages" --> Shops
    Tier2 -- "product pages" --> Shops
    UI -- "Google sign-in" --> Firebase
    Work -- "HTTPS + Firebase ID token" --> API
    API -- "verify tokens, send pushes" --> Firebase
    Firebase -- "data messages" --> FCMsvc
    GH -- "deploy hook, GHCR image" --> API
```

| Part | Role |
| :--- | :--- |
| Room | The only thing the UI reads (`Flow`s). Every change is written here first, marked `PENDING`, and uploaded later. |
| WorkManager | All network work runs in network-constrained workers with exponential backoff, so it survives process death and offline periods. |
| Tier 1 / Tier 2 | Read product pages: plain HTTP + Jsoup first; an off-screen WebView runs `product_extract.js` when the page needs JavaScript or shows a bot check. |
| Backend | Stateless REST API: auth, sync (`PUT` upserts + `/changes` feed), price coordination between phones, FCM fan-out. No sessions, so any instance can serve any request. |
| Neon | PostgreSQL that suspends when idle (free tier); Flyway migrations `V1`–`V10` run at boot. |
| Firebase | Google sign-in (ID tokens) and Cloud Messaging only. No user data is stored in Firebase. |
| GitHub Actions | Tests every backend change, publishes `ghcr.io/…/wishvault-backend`, deploys `master` through Render's deploy hook and waits for `/health/live` to report the commit. |

**Why phones read the shops:** Amazon and Flipkart refuse requests from data-centre addresses
(HTTP 429, bot-check pages), but not from phones. So phones read product pages and the server
coordinates: it decides which products are due, keeps the latest reading per product and shares it
with every user tracking that product. The server's own sweep still exists but is off (started by
hand only).

---

## Data model

### Server (PostgreSQL)

```mermaid
erDiagram
    users ||--o{ wishlists : owns
    users ||--o{ categories : owns
    users ||--o{ wishlist_items : owns
    users ||--o{ fcm_tokens : "signed in on"
    wishlists ||--o{ wishlist_items : contains
    categories |o--o{ wishlist_items : labels
    wishlist_items ||--o{ price_history : "price points"
    product_prices ||..o{ wishlist_items : "same product_hash"

    users {
        varchar id PK "Firebase UID"
        varchar email
        varchar display_name
        timestamptz last_seen_at
        timestamptz last_manual_check_at
        date observation_day
        int observation_count
        timestamptz last_check_at
        varchar last_check_kind
        boolean developer
    }
    wishlists {
        uuid id PK "client-generated"
        varchar user_id FK
        varchar name
        timestamptz updated_at
        timestamptz deleted_at "tombstone"
        bigint change_seq "sync cursor"
    }
    categories {
        uuid id PK "client-generated"
        varchar user_id FK
        varchar name
        timestamptz updated_at
        timestamptz deleted_at
        bigint change_seq
    }
    wishlist_items {
        uuid id PK "client-generated"
        varchar user_id FK
        uuid list_id FK
        uuid category_id FK "nullable"
        text name
        text url
        text normalized_url
        varchar product_hash "same product across link variants"
        numeric current_price
        numeric previous_price
        numeric target_price
        varchar currency
        varchar stock_status "IN_STOCK, OUT_OF_STOCK, GONE"
        timestamptz updated_at "user fields"
        timestamptz price_updated_at "price fields"
        timestamptz last_checked_at "bookkeeping"
        timestamptz deleted_at
        bigint change_seq
    }
    price_history {
        bigserial id PK
        uuid item_id FK
        numeric price
        timestamptz recorded_at
    }
    fcm_tokens {
        text token PK
        varchar user_id FK
        varchar device_model
    }
    product_prices {
        varchar product_hash PK
        numeric price "null: no price on the page"
        varchar currency
        varchar status "FOUND, NO_PRICE, OUT_OF_STOCK, GONE"
        timestamptz observed_at
        timestamptz gone_since
        varchar observed_by FK
    }
    job_runs {
        varchar idempotency_key PK
        varchar status "RUNNING, COMPLETED, FAILED"
        timestamptz started_at
    }
```

Only the columns that matter for the design are shown; the migrations in
`backend/src/main/resources/db/migration/` are the full schema.

Design choices:

- **Client-generated UUIDs** for lists, categories and items: the app creates them offline, so the
  ID exists before the server has seen the row, and a retried `PUT` is naturally idempotent.
- **Soft deletes** (`deleted_at`) so other devices learn about a delete through the change feed.
  Deleting a user cascades through every table (`ON DELETE CASCADE`), which is what `DELETE /me`
  relies on.
- **`change_seq`** is a server sequence assigned by a trigger on every insert and update. It is the
  sync cursor: device clocks decide who wins a conflict, but never what a device has already seen.
  The item trigger leaves `change_seq` alone when only bookkeeping columns change
  (`last_checked_at`, `content_hash`, `check_failures`, `next_check_at`), so a price check that
  finds the same price doesn't send the item back to every device.
- **Two edit times per item:** `updated_at` for the user's fields (name, note, list, target…)
  and `price_updated_at` for the price fields (current, initial, previous price). A price check moves
  only the second, so it can't overwrite an offline rename, and a late offline edit can't roll back
  a newer price.
- **`product_prices`** holds one row per product (`product_hash`), not per item: one phone's
  reading serves every user tracking that product. It is linked to items by hash, not by a foreign
  key.
- **`job_runs`** is the idempotency gate for cron-triggered jobs.

### Indexing strategy

| Index | Serves |
| :--- | :--- |
| `wishlists / categories / wishlist_items (user_id, change_seq)` | The change feed: "this user's rows changed after cursor N", read in `change_seq` order with a limit. |
| `wishlist_items (list_id)`, `(category_id)` | Cascading list deletes and the `ON DELETE SET NULL` of categories. |
| `wishlist_items (product_hash) WHERE deleted_at IS NULL` | Fan-out of a product reading to every live item tracking it; `GET /prices/due`. Partial, so tombstones don't bloat it. |
| `wishlist_items (last_checked_at ASC NULLS FIRST) WHERE status = 'ACTIVE' AND NOT is_purchased AND deleted_at IS NULL AND url IS NOT NULL` | The server sweep's queue: never-checked items first, then the oldest. Partial, so only items worth checking are indexed. |
| `price_history (item_id, recorded_at DESC)` | `GET /items/{id}/history` and the latest points of an item. |
| `fcm_tokens (user_id)` | Finding a user's devices for a push. |
| Primary keys: `users.id`, `product_prices.product_hash`, `fcm_tokens.token`, `job_runs.idempotency_key` | Point lookups and `ON CONFLICT` upserts (user provisioning, product readings, token registration, job runs). |

### Phone (Room, version 11)

| Table | Notes |
| :--- | :--- |
| `wish_list_items` | Local `Long` id for the UI and relations; `uuid` (unique index) is the server id. Same price and stock columns as the server, plus local-only `has_unread_drop`, `is_alert_dismissed`, `gone_since`. Indexed by `list_id`, `product_hash`, `uuid`. |
| `wishlists`, `category_items` | Local id + unique `uuid`, `updated_at`, `sync_status`. |
| `price_history` | Points per item (`item_id` foreign key, `ON DELETE CASCADE`). |
| `pending_deletions` | `(entity_type, uuid, deleted_at)`: local deletes are hard deletes, recorded here until uploaded as tombstones, so no query has to skip deleted rows. |
| `pending_price_observations` | Prices read by the phone, queued for `POST /prices/observations`. |
| `sync_state` | The `/changes` cursor and the account UID the local data belongs to. |

Every schema change has a tested migration (`Migration*Test`, plus `RealDataMigrationTest` on a
copy of a real database). `sync_status = PENDING` together with `updated_at` marks what needs
uploading.

---

## Sign-in and JIT user provisioning

The app requires a Google account. There is no separate sign-up: the backend creates the user the
first time it sees a valid token ("just in time").

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant S as SignInScreen / SignInViewModel
    participant CM as Credential Manager
    participant FA as Firebase Auth (SDK)
    participant W as WorkManager (Sync, PushToken)
    participant API as Ktor API
    participant V as FirebaseTokenVerifier
    participant P as UserProvisioner
    participant DB as Neon

    U->>S: "Sign in with Google"
    S->>CM: getCredential(GetSignInWithGoogleOption(server client ID))
    CM-->>U: Google account picker
    U-->>CM: picks an account
    CM-->>S: GoogleIdTokenCredential (Google ID token)
    S->>FA: signInWithCredential(GoogleAuthProvider.getCredential(token))
    FA-->>S: FirebaseUser (uid, email, name)
    Note over S: Auth gate in MainActivity swaps in the app
    FA-->>W: currentUser changed: sync now + every 6 h, register FCM token
    W->>FA: getIdToken(false) (FirebaseAuthInterceptor)
    FA-->>W: Firebase ID token (about 1 h)
    W->>API: e.g. GET /api/v1/changes?since=0<br/>Authorization: Bearer ID-token
    API->>V: verifyIdToken (RS256, audience, issuer, expiry)
    Note over V: Google's signing keys are cached by the Admin SDK
    V-->>API: FirebaseUserPrincipal(uid, email, name)
    API->>P: ensure(principal)
    alt seen in the last 10 min with the same details
        P-->>API: skip (in-memory cache)
    else
        P->>DB: INSERT INTO users … ON CONFLICT (id) DO UPDATE<br/>only if email/name changed or last_seen_at > 1 h old
        DB-->>P: ok
    end
    API->>DB: route's query, scoped to user_id = uid
    API-->>W: 200 + data
```

- **Token refresh:** an expired or invalid token gets `401` with `error="invalid_token"`;
  `TokenRefreshAuthenticator` retries the request once with `getIdToken(true)`.
- **Google's keys unreachable:** `503`, not `401`, so a temporary outage never signs the user out.
- **First sync of an account** (`AccountSession`): rows already on the phone that match the
  account's rows take the account's IDs instead of being uploaded as duplicates (lists and
  categories by name, items by `product_hash`).
- **Sign-out** uploads pending changes first (or tells the user how many would be lost), removes
  the FCM token from the server and from Firebase, clears Credential Manager state, then resets the
  local database.

---

## Sync protocol

Room is the source of truth on each device; the server is the meeting point. Sync is
**push, then pull**, run by `SyncWorker` (`SyncEngine`).

```mermaid
sequenceDiagram
    autonumber
    participant R as Room
    participant E as SyncEngine
    participant API as Ktor API
    participant DB as Neon

    Note over E: Triggers: app start / sign-in, local edit (2 s debounce),<br/>every 6 h, after a price check
    rect rgba(0, 128, 96, 0.08)
    Note over E,API: Push: lists, then categories, then items, then deletions
    E->>R: rows with sync_status = PENDING
    loop each row
        E->>API: PUT /items/{uuid} {…, updatedAt, priceUpdatedAt}
        API->>DB: upsert, each field group won by its own timestamp
        DB-->>API: row (+ new change_seq if anything changed)
        API-->>E: {applied, entity}
        E->>R: mark SYNCED, only if the row wasn't edited during the upload
    end
    E->>API: DELETE /items/{uuid}?deletedAt=… (from pending_deletions)
    end
    rect rgba(0, 96, 160, 0.08)
    Note over E,API: Pull: the change feed, page by page
    loop while hasMore
        E->>API: GET /changes?since={cursor}
        API->>DB: rows with change_seq > cursor, per user, in order
        API-->>E: lists, categories, items, tombstones, nextCursor
        E->>R: one transaction: merge the page + save nextCursor
        E->>API: GET /items/{id}/history (items new to this phone)
    end
    end
```

Rules:

- **IDs** are UUIDs made on the phone; **timestamps** are epoch milliseconds. Edit times more than a
  minute in the future are clamped to the server's clock.
- **Conflicts:** last write wins, per field group. User fields go to the newer `updatedAt`, price
  fields to the newer `priceUpdatedAt`; the server (`SyncRepository.upsertItem`) and the phone
  (`SyncEngine.applyItem`) use the same rule. A pending local row keeps whichever of its groups is
  newer than the server's.
- **Idempotent writes:** `PUT` is an upsert keyed by the client UUID. A retried `PUT` returns
  `applied: false` and the server's current row, which the phone keeps.
- **Order matters:** an item must reference a list (and category) the server already has; pushing
  lists first guarantees it. A row the server rejects (`422`) is logged and skipped, so one bad row
  can't block the rest.
- **Cursor, not clocks:** the pull asks for everything after `change_seq` N. Each page and its new
  cursor are saved in one transaction, so a pull that fails midway resumes from the last page it
  applied, and pulling a page twice changes nothing.
- **Deletes** travel as tombstones (`deleted_at`); a delete loses to a newer edit on another device.
- **Prices from pushes** (`price_drop`, `back_in_stock` FCM messages) are applied straight to Room
  without marking the row pending: the server already has them.

---

## Price checks

```mermaid
sequenceDiagram
    autonumber
    participant W as PriceCheckWorker (phone)
    participant API as Ktor API
    participant Shop as Shop page
    participant R as Room
    participant DB as Neon
    participant FCM as Firebase Cloud Messaging
    participant O as Other users' phones

    Note over W: Once a day at a random minute 07:00 to 10:00,<br/>or "Check prices" (once per 12 h per account)
    W->>API: GET /prices/due
    API->>DB: account's items whose product nobody read in 20 h
    API-->>W: itemIds
    loop each due item (4 to 10 s apart, at most 20 pages, 8 per shop)
        W->>Shop: Tier 1: HTTP GET, parse JSON-LD / meta / store markup
        alt no price and not a dead link
            W->>Shop: Tier 2: WebView + product_extract.js
        end
        W->>R: new price / out of stock / dead link (rules in PriceCheckRules, StockRules)
        W->>R: queue a pending_price_observation
    end
    W->>API: POST /prices/observations (via sync)
    API->>DB: product_prices: keep if newer than the stored reading
    API->>DB: apply to every live item with that product_hash, all users
    API->>FCM: price_drop / back_in_stock to each affected owner's devices
    FCM-->>O: data message: saved to Room, notification shown
```

- **One reading serves everyone:** a product read by any phone within 20 h isn't due for anyone,
  so shops see few requests however many users track a product.
- **Misreads:** a price below a tenth of the current one is treated as a misread (an EMI amount, an
  accessory), on the phone and on the server (`PriceCheckRules.isPlausible`, shared code). On
  Amazon only the store's own price block counts, never another product's price on the page.
- **Out of stock** is read from store markers, JSON-LD, microdata or meta tags; a sold-out page's
  price is ignored. **Dead links** (404/410, or a redirect to a home or search page) are confirmed
  by a second reading at least 20 h later, then shown as "Link broken" and no longer checked.
- **Stale pushes:** the reporting phone already applied the price at the same `checkedAt`, so the
  push it gets back is ignored as stale; only the owner's other devices show it.

---

## Failure modes and mitigations

### Hosting and database

| Failure | Mitigation |
| :--- | :--- |
| **Neon cold start**: the database suspends after about 5 minutes idle; the first query waits while it wakes. | HikariCP keeps no idle connections (`minimumIdle = 0`, no keep-alive pings), so Neon can suspend; `connectionTimeout` 10 s covers the wake-up; `initializationFailTimeout = -1` lets the server boot while Neon is still waking. Render's health check uses `/health/live` (no database), never `/health/ready`, so probes don't keep Neon awake. |
| **Render free instance asleep** (after 15 min without traffic): the next request waits about a minute. | The app's API client allows for it (connect 20 s, read 75 s, call 120 s). All sync and price uploads run in WorkManager, so the user never waits on them; a timeout is retried with backoff. |
| Database unreachable for longer. | `/health/ready` reports `503`; requests fail with `503` and the app keeps working offline from Room, retrying later. Nothing is lost: pending rows stay `PENDING`. |
| A deploy is broken. | GitHub Actions runs the backend tests before publishing the image, and the deploy job waits for `/health/live` to report the new commit. Every commit has its own image tag, so an older one can be redeployed. |
| Abuse or a buggy client loop. | Rate limits: 600 requests/min per user and 1,200 per IP (`429` + `Retry-After`); 64 KB request bodies; at most 200 price observations per user per day and 50 per request. |

### Auth and push

| Failure | Mitigation |
| :--- | :--- |
| ID token expired (they last about an hour). | `401 invalid_token` leads to one retry with a refreshed token (`TokenRefreshAuthenticator`). |
| Google's signing keys unreachable. | `503` instead of `401`: the app retries later and never signs the user out for it. |
| Provisioning on every request would be a write each time. | `UserProvisioner` caches recent users for 10 minutes, and the upsert only writes when the email or name changed or `last_seen_at` is over an hour old. |
| Account deleted on one phone while another is still signed in (its ID token stays valid for up to an hour). | The server keeps the deleted UID for 7 days (`deleted_accounts`) and answers its tokens with `410 Gone` instead of re-creating the user; the app then signs out and clears that phone (`AccountDeletionWatcher`). Signing in again gets a new UID, so it is unaffected. |
| FCM token rotated or the app uninstalled. | `onNewToken` re-registers; tokens FCM reports as unregistered are deleted on the next send. |
| Duplicate, late or out-of-order pushes. | Each push carries `checkedAt`; the phone ignores one that isn't newer than what it has (and other accounts' pushes, bought items, price rises). |

### Price reading (anti-scraping)

| Failure | Mitigation |
| :--- | :--- |
| **Shops block data-centre IPs** (Amazon bot checks, Flipkart 429). | Checks run on phones, which shops don't block; the server sweep is off. |
| **Tier 1 blocked or the price needs JavaScript.** | Tier 2: an off-screen WebView renders the page and runs `product_extract.js`. |
| Hammering a shop gets a phone blocked too. | 4–10 s random pauses, at most 20 pages per run and 8 per shop; a shop is skipped for the rest of a run after 2 failures in a row; one reading a day serves all users of a product. |
| **A shop changes its page layout.** | Saved page fixtures in `product-parsing/src/test/resources/pages/` test the parser; a run logs a shop whose pages load without prices; the backend README has a "parse health" SQL query (share of no-price readings per shop). |
| Wrong price read (another product, an EMI amount). | The plausibility rule (under 10% of the current price is ignored), Amazon read only from its own price block, out-of-stock prices ignored. |
| Dead or moved product link. | Confirmed by two readings 20 h apart, then "Link broken" and no more checks until the user edits the link. |

### Sync

| Failure | Mitigation |
| :--- | :--- |
| Same item edited on two devices. | Last write wins per field group (`updatedAt` for user fields, `priceUpdatedAt` for prices), the same rule on the server and the phone. |
| Device clock wrong. | Clocks only decide conflicts, with future times clamped to the server's; what a device has seen is tracked by the server's `change_seq`. |
| Network drops mid-sync. | Uploads are idempotent upserts; a row is only marked synced if it wasn't edited during its upload; the pull saves each page with its cursor in one transaction and resumes from there. |
| One row the server rejects. | `422` is logged and the row skipped; the rest of the sync continues. |
| Edited while signed out, or sign-out with unsent changes. | Sign-out uploads first and says how many changes would be lost before "Sign out anyway". A phone holding another account's data (an interrupted sign-out) clears it before syncing. |

### Background jobs and idempotent retries

| Failure | Mitigation |
| :--- | :--- |
| App killed or phone restarted mid-work. | All background work is WorkManager: persisted, network-constrained, retried with exponential backoff (30 s base). |
| A worker retried after partly succeeding. | Every server call it makes is idempotent: `PUT` upserts by UUID, deletes are tombstones with their own time, price observations older than the product's stored reading are ignored. |
| Two phones report the same product at once. | The product's reading is kept only if newer than the stored one, under a row lock; it is applied and pushed once (`PriceObservationTest`). |
| "Check prices" pressed on two phones. | `POST /prices/manual-check` takes the account's 12-hour slot under the user's row lock: one phone gets it. |
| **Cron sweep retried or started twice** (server sweep). | `job_runs`: one row per `Idempotency-Key`; a key that is running or completed exits at once; a failed run, or one still "running" after 3 hours, may run again. Items are claimed 25 at a time with `FOR UPDATE SKIP LOCKED`, so concurrent sweeps never take the same item; the endpoint answers `202` at once, so a slow sweep never trips the cron's timeout. |
