-- Accounts deleted with DELETE /me, by Firebase UID only (no email or name). A deleted account's
-- ID tokens stay valid for up to an hour, so a phone still signed in elsewhere could otherwise
-- re-create the user on its next request (and upload its data again). Such requests get 410 Gone
-- instead; signing in again creates a new Firebase account with a new UID, so it is unaffected.
-- Rows older than 7 days are removed when another account is deleted.
CREATE TABLE deleted_accounts (
    user_id     VARCHAR(128) PRIMARY KEY,
    deleted_at  TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);
