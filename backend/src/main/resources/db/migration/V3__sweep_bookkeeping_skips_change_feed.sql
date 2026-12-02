-- The price sweep stamps last_checked_at (and later content_hash) on every item it looks at. Those
-- columns are server bookkeeping, so such an update must not draw a new change_seq: otherwise
-- every swept item would go back to every device on its next sync, even when nothing the user
-- sees changed. Any other change (a new price, an edit) still draws one.
CREATE FUNCTION assign_item_change_seq() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'UPDATE'
        AND (to_jsonb(NEW) - 'last_checked_at' - 'content_hash' - 'change_seq')
          = (to_jsonb(OLD) - 'last_checked_at' - 'content_hash' - 'change_seq') THEN
        NEW.change_seq := OLD.change_seq;
    ELSE
        NEW.change_seq := nextval('change_seq');
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER wishlist_items_change_seq ON wishlist_items;
CREATE TRIGGER wishlist_items_change_seq BEFORE INSERT OR UPDATE ON wishlist_items
    FOR EACH ROW EXECUTE FUNCTION assign_item_change_seq();
