-- The person's full name, collected at sign-up (people now sign in with their email; there
-- is no separate username). Empty for people who registered before, until they add it.
ALTER TABLE app_user ADD COLUMN full_name VARCHAR(80);
