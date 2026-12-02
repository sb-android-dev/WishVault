-- Links the sweep can't read (dead pages, shops that keep blocking it) are checked less often:
--   check_failures  failed checks in a row; reset by a successful one
--   next_check_at   no check before this time (NULL = whenever due)
ALTER TABLE wishlist_items
    ADD COLUMN check_failures INT NOT NULL DEFAULT 0,
    ADD COLUMN next_check_at  TIMESTAMPTZ;

-- Both are sweep bookkeeping like last_checked_at: changing them alone isn't a synced change
-- (see V3).
CREATE OR REPLACE FUNCTION assign_item_change_seq() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'UPDATE'
        AND (to_jsonb(NEW) - 'last_checked_at' - 'content_hash' - 'check_failures' - 'next_check_at' - 'change_seq')
          = (to_jsonb(OLD) - 'last_checked_at' - 'content_hash' - 'check_failures' - 'next_check_at' - 'change_seq') THEN
        NEW.change_seq := OLD.change_seq;
    ELSE
        NEW.change_seq := nextval('change_seq');
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
