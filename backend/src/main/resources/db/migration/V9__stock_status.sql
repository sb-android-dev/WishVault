-- Out of stock and dead links (6.1). Phones say what each product page showed; the server keeps
-- the product's state and every item tracking it follows.
ALTER TABLE wishlist_items
    -- IN_STOCK, OUT_OF_STOCK or GONE (a dead link, confirmed); NULL: not known. Synced to devices.
    ADD COLUMN stock_status VARCHAR(16);

ALTER TABLE product_prices
    -- What the latest reading showed: FOUND, NO_PRICE, OUT_OF_STOCK or GONE.
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'FOUND',
    -- First of the dead-link readings in a row; a later one at least 20 h after it confirms it.
    ADD COLUMN gone_since TIMESTAMPTZ;

UPDATE product_prices SET status = 'NO_PRICE' WHERE price IS NULL;
