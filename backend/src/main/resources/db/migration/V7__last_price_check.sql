-- The account's last price check, from any of its phones, shown under the app's "Check prices".
ALTER TABLE users
    ADD COLUMN last_check_at   TIMESTAMPTZ,
    -- AUTO (the daily check) or MANUAL (the "Check prices" button)
    ADD COLUMN last_check_kind VARCHAR(10);
