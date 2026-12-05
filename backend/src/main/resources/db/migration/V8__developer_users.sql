-- Accounts that see the app's Developer tools (Settings -> Developer). Off for everyone; switch on
-- per account in the database:  UPDATE users SET developer = TRUE WHERE email = '...';
ALTER TABLE users
    ADD COLUMN developer BOOLEAN NOT NULL DEFAULT FALSE;
