-- Every card, bank account, loan and savings goal now has exactly one label.
--
-- 1. Anyone with an item or goal that has no label gets a label called "Me"
--    (unless they already have one; names are unique ignoring capitals).
-- 2. Those items and goals are given that "Me" label.
-- 3. label_id becomes required, and a label that is still in use can no longer
--    be deleted by the database on its own: the API moves its items to another
--    label first (DELETE /api/labels/{id}?moveTo=...). NO ACTION (not RESTRICT)
--    so deleting a whole user, which removes their items and labels together,
--    still works.
INSERT INTO item_label (user_id, name, color)
SELECT DISTINCT u.user_id, 'Me', '#2563EB'
FROM (
    SELECT user_id FROM account WHERE label_id IS NULL
    UNION
    SELECT user_id FROM savings_goal WHERE label_id IS NULL
) u
WHERE NOT EXISTS (
    SELECT 1 FROM item_label l WHERE l.user_id = u.user_id AND lower(l.name) = 'me'
);

UPDATE account a
SET label_id = (SELECT l.id FROM item_label l WHERE l.user_id = a.user_id AND lower(l.name) = 'me')
WHERE a.label_id IS NULL;

UPDATE savings_goal g
SET label_id = (SELECT l.id FROM item_label l WHERE l.user_id = g.user_id AND lower(l.name) = 'me')
WHERE g.label_id IS NULL;

ALTER TABLE account DROP CONSTRAINT IF EXISTS account_label_id_fkey;
ALTER TABLE account
    ALTER COLUMN label_id SET NOT NULL,
    ADD CONSTRAINT account_label_id_fkey FOREIGN KEY (label_id) REFERENCES item_label (id);

ALTER TABLE savings_goal DROP CONSTRAINT IF EXISTS savings_goal_label_id_fkey;
ALTER TABLE savings_goal
    ALTER COLUMN label_id SET NOT NULL,
    ADD CONSTRAINT savings_goal_label_id_fkey FOREIGN KEY (label_id) REFERENCES item_label (id);
