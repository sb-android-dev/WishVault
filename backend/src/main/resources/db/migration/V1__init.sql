-- WishVault initial schema.
--
-- Rows the app creates (lists, categories, items) use client-generated UUIDs, because the app
-- works offline and creates them before it can reach the server. Deletes are soft
-- (`deleted_at`) so other devices learn about them through the change feed.
--
-- Timestamps:
--   created_at / updated_at  when the user made the change, as reported by the device; used for
--                            last-write-wins between devices.
--   change_seq               server-assigned on every insert or update; the sync cursor. Device
--                            clocks can be wrong, so the change feed never relies on them.

-- Monotonic counter behind every change_seq column.
CREATE SEQUENCE change_seq;

CREATE FUNCTION assign_change_seq() RETURNS trigger AS $$
BEGIN
    NEW.change_seq := nextval('change_seq');
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Users, keyed by Firebase UID (the ID token's `sub` claim). Created on first request.
CREATE TABLE users (
    id            VARCHAR(128) PRIMARY KEY,
    email         VARCHAR(320) NOT NULL,
    display_name  VARCHAR(255),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at  TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE wishlists (
    id          UUID         PRIMARY KEY,
    user_id     VARCHAR(128) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name        VARCHAR(100) NOT NULL,
    emoji       VARCHAR(16)  NOT NULL DEFAULT '',
    sort_index  INT          NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    deleted_at  TIMESTAMPTZ,
    change_seq  BIGINT       NOT NULL
);

CREATE TABLE categories (
    id          UUID         PRIMARY KEY,
    user_id     VARCHAR(128) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name        VARCHAR(100) NOT NULL,
    color       INT          NOT NULL, -- ARGB, as stored by the app
    background  INT          NOT NULL,
    icon        VARCHAR(64)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    deleted_at  TIMESTAMPTZ,
    change_seq  BIGINT       NOT NULL
);

CREATE TABLE wishlist_items (
    id               UUID          PRIMARY KEY,
    user_id          VARCHAR(128)  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    list_id          UUID          NOT NULL REFERENCES wishlists (id) ON DELETE CASCADE,
    category_id      UUID          REFERENCES categories (id) ON DELETE SET NULL,
    name             TEXT          NOT NULL,
    note             TEXT          NOT NULL DEFAULT '',
    url              TEXT,
    normalized_url   TEXT,
    product_hash     VARCHAR(64),  -- same product across share-link variants; groups sweep fetches
    image_url        TEXT,
    priority         SMALLINT      NOT NULL DEFAULT 0,
    -- Prices are optional: the app allows wishes without a price or target.
    current_price    NUMERIC(12,2),
    initial_price    NUMERIC(12,2),
    previous_price   NUMERIC(12,2),
    target_price     NUMERIC(12,2),
    currency         VARCHAR(10),
    status           VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE'
                     CHECK (status IN ('ACTIVE', 'TARGET_REACHED', 'PAUSED')),
    is_purchased     BOOLEAN       NOT NULL DEFAULT FALSE,
    purchased_at     TIMESTAMPTZ,
    target_date      TIMESTAMPTZ,
    content_hash     VARCHAR(64),  -- hash of the last fetched page details; skips unchanged pages
    last_checked_at  TIMESTAMPTZ,  -- NULL = never checked by the server, so swept first
    created_at       TIMESTAMPTZ   NOT NULL,
    updated_at       TIMESTAMPTZ   NOT NULL,
    deleted_at       TIMESTAMPTZ,
    change_seq       BIGINT        NOT NULL
);

-- Append-only time series behind the price charts.
CREATE TABLE price_history (
    id           BIGSERIAL     PRIMARY KEY,
    item_id      UUID          NOT NULL REFERENCES wishlist_items (id) ON DELETE CASCADE,
    price        NUMERIC(12,2) NOT NULL,
    recorded_at  TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- FCM registration tokens; a user has one per signed-in device.
CREATE TABLE fcm_tokens (
    token         TEXT         PRIMARY KEY,
    user_id       VARCHAR(128) NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_model  VARCHAR(100),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Idempotency gate for cron-triggered jobs: one row per run attempt.
CREATE TABLE job_runs (
    idempotency_key  VARCHAR(128) PRIMARY KEY,
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    started_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at     TIMESTAMPTZ,
    items_processed  INT          NOT NULL DEFAULT 0,
    error            TEXT
);

CREATE TRIGGER wishlists_change_seq BEFORE INSERT OR UPDATE ON wishlists
    FOR EACH ROW EXECUTE FUNCTION assign_change_seq();
CREATE TRIGGER categories_change_seq BEFORE INSERT OR UPDATE ON categories
    FOR EACH ROW EXECUTE FUNCTION assign_change_seq();
CREATE TRIGGER wishlist_items_change_seq BEFORE INSERT OR UPDATE ON wishlist_items
    FOR EACH ROW EXECUTE FUNCTION assign_change_seq();

-- Change feed: "everything of this user's changed after cursor N".
CREATE INDEX idx_wishlists_user_seq ON wishlists (user_id, change_seq);
CREATE INDEX idx_categories_user_seq ON categories (user_id, change_seq);
CREATE INDEX idx_items_user_seq ON wishlist_items (user_id, change_seq);

CREATE INDEX idx_items_list ON wishlist_items (list_id);
CREATE INDEX idx_items_category ON wishlist_items (category_id);
CREATE INDEX idx_items_product_hash ON wishlist_items (product_hash) WHERE deleted_at IS NULL;
-- Sweep: oldest-checked tracked items first.
CREATE INDEX idx_items_sweep ON wishlist_items (last_checked_at ASC NULLS FIRST)
    WHERE status = 'ACTIVE' AND NOT is_purchased AND deleted_at IS NULL AND url IS NOT NULL;
CREATE INDEX idx_history_item_time ON price_history (item_id, recorded_at DESC);
CREATE INDEX idx_fcm_user ON fcm_tokens (user_id);
