# WishVault: Price Drop Tracker

An offline-first Android wishlist that watches prices for you. Save products from Amazon, Flipkart
or any shop with one share, and WishVault tells you when they get cheaper, go out of stock or come
back.

- **Android app** (`app/`): Kotlin, Jetpack Compose with Material 3, Room, WorkManager, Hilt.
  Works fully offline; Android 8.0 or newer.
- **Backend** (`backend/`): Ktor on Render with Neon PostgreSQL. Syncs your wishlist across
  devices and shares price readings between everyone tracking the same product.
- **Shared parsing** (`product-parsing/`): the product-page and price parser, used by both, so the
  phone and the server read pages the same way.

How it fits together, with diagrams: **[ARCHITECTURE.md](ARCHITECTURE.md)**.

---

## Features

**Wishlists**
- Several wishlists, categories, priorities, notes, target dates with reminders.
- Add from any shopping app with **Share → WishVault**; the title, image and price fill in by
  themselves. Short links (`amzn.in/d/…`, `fkrt.it`, `bit.ly`, …) are resolved.
- Each item keeps its own currency; totals are grouped by currency ("₹12,500 + $40").
- Stats, a home-screen widget, JSON backup and restore, and CSV export.
- Light and dark themes, with Material You colours on Android 12+.

**Price tracking**
- Prices are checked once a day, plus a "Check prices" button (once every 12 hours).
- A **Price Drop Alert** card on Home, notifications with the old and new price, and a price
  history chart per item.
- Set a **target price** to be told when an item reaches it.
- "Out of stock" and "Back in stock", and a "Link broken" warning when a product page is gone.

**Your account**
- Sign in with Google. Your wishlist syncs between your devices and is backed up to the cloud.
- Everything works offline; changes sync when you're back online.
- Delete your account and all its data at any time: Settings → Account → **Delete account**
  ([privacy policy](https://wishvault-api.onrender.com/privacy)).

---

## Using the app

WishVault isn't on Google Play yet (an Internal Testing release is the next step). Until then,
install a build from Android Studio (see below) or an APK shared with you.

1. **Sign in** with your Google account.
2. **Add a wish:** in Amazon, Flipkart or a browser, tap **Share → WishVault**. Or tap **Add item**
   and paste a link (a copied link is offered automatically), or type the details yourself.
3. **Set a target price** on the item (optional) to be alerted when it gets there.
4. **Allow notifications** when asked, to get price-drop and back-in-stock alerts.
5. Prices are checked each morning. **⋮ → Check prices** checks everything now.

Tips: tap a price-drop card's **View deal** to open the product; dismiss a card once you've seen
it; mark an item **Purchased** to stop tracking it.

---

## For Android developers

### Requirements

- Android Studio (a recent stable version with Android Gradle Plugin 9 support).
- JDK 17 or newer to run Gradle. Missing JDKs are downloaded automatically (Foojay toolchains).
- A phone or emulator with Android 8.0+ and Google Play services (for sign-in and push).

### Build and run

```sh
git clone https://github.com/sb-android-dev/WishVault.git
cd WishVault
./gradlew :app:installDebug        # or Run ▶ in Android Studio
```

`app/google-services.json` (the Firebase client configuration) is in the repository, so the app
builds as is. **Google sign-in only works for signing keys registered in Firebase**: add your
debug key's SHA-1 and SHA-256 (`./gradlew signingReport`) to the Firebase project
(Project settings → Your apps → Android app), or ask the project owner to.

By default every build talks to the live backend. To use another server:

```sh
./gradlew :app:installDebug -PwishvaultApiBaseUrl=https://my-server.example.com/
```

It must be `https` (the app blocks plain HTTP). For a backend on your machine, expose it through
an HTTPS tunnel.

### Tests

```sh
./gradlew :app:testDebugUnitTest          # app unit tests (JVM)
./gradlew :product-parsing:test           # parser tests, incl. saved shop pages
./gradlew :app:connectedDebugAndroidTest  # on a connected device: Room migrations, sync engine,
                                          # push handling, Compose UI tests
./gradlew :app:lintDebug                  # lint
```

The Compose UI tests need the device screen unlocked.

### Project layout

```
app/src/main/java/com/sbdev/project/wishvault/
  ui/          Compose screens (home, detail, editor, lists, stats, settings, sign-in) + ViewModels
  domain/      models, repository interfaces, price and stock rules
  data/
    local/       Room database, DAOs, migrations
    sync/        SyncEngine + SyncWorker (push, then pull from the change feed)
    remote/      WishVaultApi (OkHttp + kotlinx.serialization), Firebase token handling
    pricecheck/  daily and manual price checks
    linkpreview/ Tier 1 (HTTP + Jsoup) and Tier 2 (off-screen WebView) page readers
    push/        FCM: price-drop and back-in-stock messages
    auth/        Credential Manager + Firebase sign-in
  widget/      home-screen widget (Glance)
app/schemas/   exported Room schemas (used by the migration tests)
```

---

## For backend developers

Full guide, every setting and endpoint: **[backend/README.md](backend/README.md)**.

```sh
cd backend
./gradlew test     # unit + database tests (embedded PostgreSQL, no Docker needed)
./gradlew run      # start locally on :8080 (needs DATABASE_URL and Firebase credentials)
```

- Settings are environment variables (`DATABASE_URL`, `FIREBASE_SERVICE_ACCOUNT_JSON`, …); for local
  runs keep them in `backend/.env.local`, which is git-ignored. **Never commit the Firebase
  service-account key.**
- Database migrations (Flyway, `backend/src/main/resources/db/migration`) run at startup.
- **Deployment:** every push to `master` that touches the backend is tested by GitHub Actions,
  published as a Docker image to GHCR and deployed to Render; the workflow waits until
  `/health/live` reports the new commit.

---

## Adding or fixing a shop

Prices are read by `product-parsing` (structured data first: JSON-LD, meta tags, microdata; then
store-specific rules for Amazon and Flipkart) and, when a page needs JavaScript, by
`app/src/main/assets/product_extract.js` in a WebView.

When a shop's prices stop being read (the backend README has a "parse health" query to spot it):

1. Save one of its product pages, trimmed to the parts that matter, in
   `product-parsing/src/test/resources/pages/`.
2. Add it with the expected title, price, currency and availability to `ProductPageFixturesTest`.
3. Fix `ProductPageParser` until `./gradlew :product-parsing:test` passes. The phone and the server
   both get the fix.

---

## Release builds

```sh
./gradlew :app:bundleRelease   # minified (R8) and resource-shrunk .aab
```

Sign it with the upload key (Android Studio → Build → Generate Signed App Bundle) and keep
`app/build/outputs/mapping/release/mapping.txt` for Play Console, so crash reports show real
class names. The keep rules are audited in `app/proguard-rules.pro`.

Play Console privacy answers (Data safety, account deletion, app access):
[docs/play-console-data-safety.md](docs/play-console-data-safety.md).

---

## Contributing

Branches: feature branches → `develop` (pull request) → `master`. `master` is what's deployed.
