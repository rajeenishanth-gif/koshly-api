-- Plans: Basic (free), Premium ($7.99) and Premium Plus ($12.99), with a 7-day free trial of
-- Premium for every new person.
--
-- 1. trial_ends_at on each person's row: 7 days after they first used Koshly. People who were
--    already here get 7 days from when they joined (most of whom are therefore past it).
ALTER TABLE app_user ADD COLUMN trial_ends_at TIMESTAMPTZ;
UPDATE app_user SET trial_ends_at = created_at + INTERVAL '7 days' WHERE trial_ends_at IS NULL;
ALTER TABLE app_user ALTER COLUMN trial_ends_at SET DEFAULT (now() + INTERVAL '7 days');
ALTER TABLE app_user ALTER COLUMN trial_ends_at SET NOT NULL;

-- 2. The plan names change from countries ('koshly', 'koshly_2', 'koshly_3') to the new plans.
--    Each plan's limits (countries, banks) now come from the code (access/Plan.java), so a
--    price or limit change doesn't need a database change; max_countries stays for old rows.
UPDATE subscription SET plan = 'premium' WHERE plan = 'koshly';
UPDATE subscription SET plan = 'premium_plus' WHERE plan IN ('koshly_2', 'koshly_3');
ALTER TABLE subscription ADD CONSTRAINT subscription_plan_check CHECK (plan IN ('premium', 'premium_plus'));
ALTER TABLE subscription ALTER COLUMN max_countries SET DEFAULT 1;
