-- Sync conflicts (6.1): an item's price fields (current, initial and previous price) get their own
-- edit time. A price check moves only this one, so a user's offline edit to the name, note or list
-- no longer loses to it, and a late offline edit no longer rolls back a newer price. Each group is
-- won by its own timestamp.
ALTER TABLE wishlist_items ADD COLUMN price_updated_at TIMESTAMPTZ;
UPDATE wishlist_items SET price_updated_at = updated_at;
ALTER TABLE wishlist_items ALTER COLUMN price_updated_at SET NOT NULL;
