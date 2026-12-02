-- The sweep can't read some shops' pages (bot checks). After it is blocked on an item twice in a
-- row, check_blocked tells the item's devices to check that one themselves (the app's on-device
-- checker, which can pass bot checks with a WebView) and upload what they find. A successful
-- server check clears it.
--
-- Unlike the other sweep bookkeeping, this column is synced: changing it draws a new change_seq
-- (V3/V4 leave it out of the exclusions), so devices learn when it flips, and only then.
ALTER TABLE wishlist_items ADD COLUMN check_blocked BOOLEAN NOT NULL DEFAULT FALSE;
