# WishVault backend

Ktor server the WishVault app syncs with. Separate Gradle build from the Android app; run
commands from this folder.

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
./gradlew run           # start locally (needs DATABASE_URL)
./gradlew buildFatJar   # build/libs/wishvault-backend.jar
```

## Endpoints so far

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health/live` | Process is up |
| `GET` | `/health/ready` | Database reachable (`SELECT 1`), else `503` |
| `GET` | `/api/v1/me` | Signed-in user's profile (creates the account on first request) |

Everything under `/api/v1` needs `Authorization: Bearer <Firebase ID token>`: a missing token is
`401`, an invalid or expired one is `401` with `error="invalid_token"` (refresh and retry), and
`503` means the token couldn't be checked right now (don't sign the user out).

Errors are RFC 7807 `application/problem+json` bodies that include the request's `X-Request-Id`.
