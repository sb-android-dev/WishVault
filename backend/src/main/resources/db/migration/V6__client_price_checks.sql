-- Phones check prices now: the big shops refuse the server's address, but not the phones'. The
-- server shares what one phone read with everyone tracking the same product.

-- Latest page price per product, as a phone read it (price NULL: the page showed none).
CREATE TABLE product_prices (
    product_hash VARCHAR(64)   PRIMARY KEY,
    price        NUMERIC(12, 2),
    currency     VARCHAR(10),
    observed_at  TIMESTAMPTZ   NOT NULL,
    observed_by  VARCHAR(128)  REFERENCES users (id) ON DELETE SET NULL,
    -- CHECK (a price check) or PREVIEW (the price the link preview filled in when adding)
    source       VARCHAR(10)   NOT NULL
);

ALTER TABLE users
    -- Last use of the app's "Check prices" button: once per 12 hours per account.
    ADD COLUMN last_manual_check_at TIMESTAMPTZ,
    -- Price observations reported on observation_day, for the daily cap.
    ADD COLUMN observation_day      DATE,
    ADD COLUMN observation_count    INT NOT NULL DEFAULT 0;
