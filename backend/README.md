# WishVault backend

Ktor server the WishVault app syncs with. Separate Gradle build from the Android app; run
commands from this folder.

Product-page parsing (link normalization, price and page parsing, price-change rules) lives in
`../product-parsing`, a plain Kotlin/JVM build that both the backend and the app include, so they
read pages and compare prices the same way. Its tests: `./gradlew :product-parsing:test`. The
Docker image is built from the repository root for this reason (`docker build -f backend/Dockerfile .`).

## Configuration

All settings come from environment variables:

| Variable | Required | Notes |
| :--- | :--- | :--- |
| `DATABASE_URL` | yes | Neon connection string (`postgresql://user:pass@host/db?sslmode=require`, use the `-pooler` host) or a JDBC URL |
| `DATABASE_USER` / `DATABASE_PASSWORD` | no | Override the credentials in `DATABASE_URL` |
| `DATABASE_POOL_SIZE` | no | Default 5 (Neon free-tier friendly) |
| `PORT` | no | Default 8080 |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | yes* | The Firebase service-account key (the JSON itself, minified); used to verify sign-in tokens |
| `GOOGLE_APPLICATION_CREDENTIALS` | yes* | Alternative for local runs: path to the key file |
| `FIREBASE_PROJECT_ID` | no | If set, the key must belong to this project (`my-wishlist-b049f`) |
| `CRON_SECRET` | no | Secret a sweep trigger sends as `X-Cron-Secret` (32+ characters, e.g. `openssl rand -hex 32`); unset turns `/internal/jobs/*` off |
| `PRICE_RECHECK_HOURS` | no | Default 20: a product a phone read within this many hours isn't due for another check (`GET /api/v1/prices/due`); also the server sweep's interval |
| `CONTACT_EMAIL` | no | Contact address shown on `/privacy` and `/delete-account`; unset leaves a `{{CONTACT_EMAIL}}` placeholder (logged as a warning) |
| `BEHIND_PROXY` | no | `true` on hosts with a load balancer: the last `X-Forwarded-For` hop becomes the client IP for rate limiting |

\* One of the two is required. Never commit the key; `.gitignore` covers `*-firebase-adminsdk-*.json`.

Database migrations (`src/main/resources/db/migration`) run automatically at startup.

For local runs, keep the variables in `backend/.env.local` (git-ignored). Quote values, since
Neon URLs contain `&`. To fetch the pooled URL with the Neon CLI:

```sh
neon login
echo "DATABASE_URL='$(neon cs production --project-id odd-frog-84241008 --pooled)'" > .env.local
set -a; . ./.env.local; set +a; ./gradlew run
```

## Commands

```sh
./gradlew test          # unit + database tests (downloads an embedded PostgreSQL, no Docker needed)
./gradlew :product-parsing:test   # shared parser tests
./gradlew run           # start locally (needs DATABASE_URL)
./gradlew buildFatJar   # build/libs/wishvault-backend.jar
```

## Deployment (Render)

`.github/workflows/backend.yml` tests every change under `backend/` and builds the Docker image.
Every push also publishes `ghcr.io/sb-android-dev/wishvault-backend:<commit>` and
`:<branch>` (e.g. `:feature-phase-3-backend`), so a branch can be tried on the host by hand. On
`master` it also tags `:latest`, deploys the commit to Render through the service's deploy hook,
and waits until `/health/live` reports the new commit.

The image doesn't depend on Render: any container host (Fly.io, Koyeb, Cloud Run) can run it with
the same environment variables; only the workflow's `deploy` job is host-specific.

One-time setup:

1. Publish an image (any push; for the first service, use the branch or `latest` tag). Its first publish creates a
   **private** GHCR package: make it public (GitHub → Packages → wishvault-backend → Package
   settings → Change visibility), or give Render a registry credential for it.
2. Render → New → **Web Service** → Existing image `ghcr.io/sb-android-dev/wishvault-backend:latest`:
   - Region: **Singapore** (next to Neon's `ap-southeast-1`); instance type: Free.
   - Health check path: `/health/live`. Not `/health/ready`: probing that would keep Neon awake.
   - **Keep the Image URL at `:latest`**, never a commit tag (`:6c65a2f…`) or a digest
     (`@sha256:…`). The workflow deploys each `master` commit by passing its image to the deploy
     hook, but that only applies to that one deploy: whenever Render deploys by itself (saving an
     environment variable, Manual Deploy, a restart) it uses the Image URL. A pinned URL then
     brings back that old build, which lacks newer endpoints and can't write to the newer schema.
     Check after any redeploy that `/health/live` reports the latest `master` commit.
   - Environment: `DATABASE_URL` (Neon **pooled** URL), `FIREBASE_SERVICE_ACCOUNT_JSON` (the key
     JSON on one line), `FIREBASE_PROJECT_ID=my-wishlist-b049f`, `BEHIND_PROXY=true`.
     Render sets `PORT` itself; the server listens on it.
3. GitHub repo → Settings → Secrets and variables → Actions: secret `RENDER_DEPLOY_HOOK_URL`
   (Render service → Settings → Deploy Hook) and variable `BACKEND_URL` (`https://<name>.onrender.com`).
   Until `BACKEND_URL` is set, the deploy job is skipped.
4. Server price sweep (optional, off by default): generate a secret (`openssl rand -hex 32`), set
   it as `CRON_SECRET` on Render and as the `CRON_SECRET` repository secret.
   `.github/workflows/sweep.yml` then runs a sweep when started by hand ("Run workflow"); it has no
   schedule, since phones check prices (see "Price checks").

Free Render instances sleep after 15 minutes without traffic; the next request waits about a
minute while the instance (and then Neon) wakes up.

## Endpoints so far

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health/live` | Process is up |
| `GET` | `/health/ready` | Database reachable (`SELECT 1`), else `503` |
| `GET` | `/privacy` | Privacy policy (public HTML page; the Play listing links to it) |
| `GET` | `/delete-account` | How to delete an account, also without the app (public HTML page, for Play) |
| `GET` | `/api/v1/me` | Signed-in user's profile (creates the account on first request); `developer: true` shows the app's Developer tools (set by hand: `UPDATE users SET developer = TRUE WHERE email = '...'`) |
| `DELETE` | `/api/v1/me` | Delete the account: all data, then the Firebase sign-in account |
| `POST` | `/api/v1/devices/token` | Register this device's FCM token `{token, deviceModel}` (moves it from any other account) |
| `DELETE` | `/api/v1/devices/token` | Unregister it on sign-out `{token}` (body, so tokens stay out of logs) |
| `PUT` | `/api/v1/lists/{id}`, `/categories/{id}`, `/items/{id}` | Create or update; last write wins on `updatedAt` |
| `DELETE` | `/api/v1/lists/{id}`, `/categories/{id}`, `/items/{id}` | Soft delete (`?deletedAt=` millis, default now); deleting a list deletes its items |
| `GET` | `/api/v1/changes?since={cursor}&limit={n}` | Everything changed after the cursor, tombstones included |
| `GET` | `/api/v1/items/{id}/history` | Price points, oldest first |
| `POST` | `/api/v1/prices/observations` | Prices the phone read `{observations: [{itemId, price, currency, checkedAt, source}]}` (at most 50); shared with everyone tracking the product. Returns `{accepted}` |
| `GET` | `/api/v1/prices/due` | `{itemIds}`: the caller's items whose product no phone has read within `PRICE_RECHECK_HOURS` |
| `POST` | `/api/v1/prices/manual-check` | Takes the account's "Check prices" slot: `{granted, nextAllowedAt}`, once per 12 hours |
| `POST` | `/api/v1/prices/checks` | `{kind, finishedAt}`: a price check a phone finished (`AUTO` daily, `MANUAL` "Check prices"); 204 |
| `GET` | `/api/v1/prices/status` | `{lastCheckAt, lastCheckKind, nextManualCheckAt}`: the account's last check from any phone, and when "Check prices" comes back (null: now) |
| `POST` | `/internal/jobs/price-sweep` | Start a price sweep in the background: `202` at once. Needs `X-Cron-Secret` and an `Idempotency-Key`; `404` when `CRON_SECRET` is unset |

### Price checks (phones)

The big shops (Amazon, Flipkart) refuse requests from data-centre addresses like the server's, but
not from phones, so **phones check prices** and the server coordinates:

- Each phone checks once a day (a random time between about 07:00 and 10:00 local), only the
  items `GET /prices/due` lists: a product any user's phone read within `PRICE_RECHECK_HOURS` isn't
  due, so one read a day serves everyone tracking it and shops see few requests.
- What a phone read is reported to `POST /prices/observations` (`source` `CHECK`; `PREVIEW` for
  the price the link preview filled in when adding an item). Typed prices are never reported.
  Only for the caller's own items (the item's `product_hash` decides the product), at most 200 a
  day per user, none older than 7 days; `checkedAt` is clamped to now.
- The server keeps the product's latest reading (`product_prices`), notes the check on every item
  of the product (`last_checked_at`, bookkeeping), and applies the price to every live, not bought
  item tracking it, of every user, with the same rules as the sweep (below). Each **drop** is
  pushed to that item's owner. The reporting phone already applied the price at the same
  `checkedAt`, so the push is stale there (the app's `PriceDropHandler`) and only its owner's other
  devices show it.
- "Check prices" in the app: `POST /prices/manual-check` grants it once per 12 hours per account
  (all devices share the slot).
- Each phone reports a check it finished to `POST /prices/checks`; the app shows the account's
  last one (time, and Auto or Manual) under "Check prices", from `GET /prices/status`. Phones only
  check while signed in.
- A price below a tenth of the current one is taken as a misread (an EMI amount, an accessory),
  not a sale: the phone neither applies nor shares it, and the server ignores it too
  (`PriceCheckRules.isPlausible`, shared by both).

**Is a shop's page parsing broken?** When a shop changes its pages, its readings turn into "no
price" (a null `price`). Run in Neon to see each shop's share over the last 3 days:

```sql
SELECT substring(i.url FROM '^https?://(?:www\.|m\.)?([^/]+)') AS store,
       count(*) FILTER (WHERE p.price IS NULL) AS no_price,
       count(*) AS products_read
FROM product_prices p
CROSS JOIN LATERAL (SELECT url FROM wishlist_items w WHERE w.product_hash = p.product_hash LIMIT 1) i
WHERE p.observed_at > now() - INTERVAL '3 days'
GROUP BY store
ORDER BY no_price DESC;
```

A shop with most of its products at `no_price` needs its parser fixed: save one of its pages
(trimmed) in `product-parsing/src/test/resources/pages/`, add it to `ProductPageFixturesTest`,
and fix `ProductPageParser` against it. Phones also log `pages load but show no price` for it.

### Price sweep (server, off by default)

Kept for sources the server can read (and later, shops' affiliate APIs). A sweep runs at most once per `Idempotency-Key` (`job_runs`; a failed run, or one still marked
running after 3 hours, may run again). It claims due items 25 at a time with
`FOR UPDATE SKIP LOCKED`, stamps `last_checked_at` (bookkeeping only: it doesn't put the item back
in the change feed), and loads each product page once however many items track it. At most 2,000
items per run; the rest wait for the next one.

It is polite to shops: at most 3 pages load at once, each after a random 1.5–4 s pause, with a
rotating browser `User-Agent`. A store that answers with a bot check (or 403/429/503/529) is left
alone for 10 minutes, doubling per block in a row up to 2 hours; its skipped items keep their
place in line for the next sweep. A link that fails (`check_failures`) is held back
(`next_check_at`) for the recheck interval × 2^(failures − 1), at most 30 days; a readable page
resets it. Sync reports `lastCheckedAt` only for checks that read the page, so a failed check
never makes a phone put off checking a `check_blocked` item itself. Each product that gives no price is logged with its store, the reason (`blocked: HTTP
529`, `failed: HTTP 404`, …) and the item ids tracking it, and the summary line counts pages found /
no price / blocked / failed.

When a page shows a different price, the item gets it (`current_price`, `previous_price`, a
`price_history` point; a synced change, so devices pull it). Prices in another currency than the
item's, or below 10% of the current price (likely a misread), are ignored; a wish saved without a
price takes the page's. A **drop** is pushed once per new price to the owner's devices as an FCM
data-only, high-priority message in the app's `PriceDropMessage` format (`type=price_drop`, `uid`,
`itemId`, `newPrice`, `oldPrice`, `currency`, `checkedAt`); the app saves it and shows the
notification itself, even when closed. Tokens FCM reports as unregistered are deleted.

After two bot checks in a row the sweep sets the item's `checkBlocked` (synced, in `ItemDto`), and
a readable page clears it. The app no longer reads it, since phones check every item now.

Everything under `/api/v1` needs `Authorization: Bearer <Firebase ID token>`: a missing token is
`401`, an invalid or expired one is `401` with `error="invalid_token"` (refresh and retry), and
`503` means the token couldn't be checked right now (don't sign the user out). `410` means the
account was deleted (`DELETE /me`, usually from another phone): sign out and clear local data.

### Sync rules

- IDs are UUIDs the app generates; timestamps are epoch milliseconds.
- `PUT` returns `{applied, entity}`. `applied: false` means the server already had a version at
  least as new (a retry, or another device's newer edit); keep the returned `entity`.
- Edit times more than a minute in the future are clamped to the server clock.
- Items must reference one of the caller's lists (and categories); sync those first (`422` otherwise).
- Every new `currentPrice` on an item is recorded as a price-history point.
- `GET /changes`: start with `since=0`, then pass `nextCursor`; repeat while `hasMore` is true.
  The cursor is a server-assigned sequence (`change_seq`), never a device clock.

### Limits

- 600 requests/minute per signed-in user and 1,200 per client IP (everything except
  `/health/live`, which the host's health check should use). Over the limit: `429` with
  `Retry-After` (seconds); back off and retry.
- Request bodies up to 64 KB; larger ones get `413`.

Errors are RFC 7807 `application/problem+json` bodies that include the request's `X-Request-Id`.
