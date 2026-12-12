# Play Console: privacy and Data safety answers

Answers for the Play Console's **App content** pages, worked out from what the app and backend
actually do (see [the privacy policy](../backend/src/main/resources/legal/privacy.html) and
[ARCHITECTURE.md](../ARCHITECTURE.md)). Re-check them whenever the app starts sending new data.

Public pages, served by the backend:

| Page | URL |
| :--- | :--- |
| Privacy policy | `https://wishvault-api.onrender.com/privacy` |
| Delete account (web) | `https://wishvault-api.onrender.com/delete-account` |

Before publishing: set `CONTACT_EMAIL` on Render (Environment), otherwise the pages show
`{{CONTACT_EMAIL}}`. The first visit after the server has slept takes up to a minute; open both
pages once before submitting a review.

---

## Privacy policy

App content → **Privacy policy**: `https://wishvault-api.onrender.com/privacy`

## App access

App content → **App access**: "All or some functionality is restricted". The app needs a Google
sign-in; any Google account works, no invitation or special account needed. Instructions for
reviewers: "Tap *Sign in with Google* and use any Google account."

## Ads

**No**, the app doesn't contain ads.

## Advertising ID

App content → **Advertising ID**: **No**, the app doesn't use an advertising ID.

The release build's merged manifest has no `com.google.android.gms.permission.AD_ID` permission:
there are no ad, analytics or attribution libraries (Firebase Auth and Messaging don't add it).
On Android 13+ an app without that permission gets a zeroed ID anyway. The app manifest also
removes `AD_ID` (`tools:node="remove"`), so a library can't add it unnoticed. If ads or analytics
are ever wanted, that line must go, and this answer, the Data safety "Device or other IDs" entry
and the privacy policy all need to change. Check with
`grep AD_ID app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml`.

## Data safety

### Data collection and security

| Question | Answer |
| :--- | :--- |
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** (HTTPS only; the app blocks plain HTTP) |
| Which of the following methods of account creation does your app support? | **OAuth** (Sign in with Google) |
| Do you provide a way for users to request that their data is deleted? | **Yes**: in the app (Settings → Account → Delete account) and on the web (`/delete-account`) |

### Data types

"Collected" means sent off the device. Service providers that process data for us (Firebase,
Render, Neon) don't count as **sharing**, and the price readings other users see are product
prices, not user data, so **nothing is shared**.

| Category → type | Collected | Shared | Optional? | Purposes |
| :--- | :--- | :--- | :--- | :--- |
| Personal info → **Name** | Yes | No | Required (comes with Google sign-in) | App functionality, Account management |
| Personal info → **Email address** | Yes | No | Required | App functionality, Account management |
| Personal info → **User IDs** (Firebase account ID) | Yes | No | Required | App functionality, Account management |
| App activity → **Other user-generated content** (wishlists, items, notes, links, prices, price history) | Yes | No | Required (synced for every signed-in user) | App functionality |
| App activity → **App interactions** (time of the last price check, daily reading counts) | Yes | No | Required | App functionality, Fraud prevention, security, and compliance |
| Device or other IDs → **Device or other IDs** (push notification token) | Yes | No | Required | App functionality |

For each type: **processed ephemerally: No** (it is stored).

Not collected (stay on the phone, or never read): location, photos and videos (in-app photos stay
on the device), contacts, messages, files, calendar, financial info, health, web browsing,
app info and performance (no crash reporting or analytics), audio.

Notes:
- **Photos are not collected.** Users can add their own photo to an item (Android's Photo Picker
  or the system camera; the app declares no photo, storage or camera permission). The image is
  copied into the app's private storage on the phone and never leaves it: sync sends only web
  image links (`https://…`; `SyncMappers.isWebImage` drops local ones) and backups leave local
  photos out. Play counts data as collected only when it is sent off the device, so the answer for
  **Photos and videos** is *not collected*.
  **When 4.2.4 (photo cloud storage) ships, this changes:** declare Photos and videos → **Photos**
  as collected (App functionality; optional, since adding a photo is the user's choice), and update
  the privacy policy's "stays on your phone" paragraph.
- The phone's **model name** is sent with the push token, to tell a user's devices apart. It
  isn't an identifier; it is covered by the Device IDs entry above.
- **IP addresses** reach the server with every request and are used only for rate limiting; they
  aren't stored or used to derive location, so they aren't declared as location.
- The **Google profile photo** is loaded from Google by the app and never sent to the backend.

## Account deletion

App content → **Data safety** (and the account-deletion question):
- Delete account URL: `https://wishvault-api.onrender.com/delete-account`
- In-app path: **Settings → Account → Delete account**. It calls `DELETE /api/v1/me`, which deletes
  all the account's data and then its Firebase sign-in account, and the app signs out and clears
  the phone.
- Data kept after deletion: none linked to the user's identity. Product price readings stay as
  anonymous product data (`product_prices.observed_by` is set to NULL). The deleted Firebase UID
  alone is kept for 7 days (`deleted_accounts`, V11) so other phones still signed in get `410 Gone`
  and clear themselves instead of re-creating the account.

## Target audience and content

- Target age group: **13 and over** (the privacy policy says the app isn't directed at children
  under 13).
- Content rating questionnaire: a shopping/utility app with no user-to-user communication, no
  user-visible content from other users, no location sharing, no purchases inside the app (links
  open the shops).
