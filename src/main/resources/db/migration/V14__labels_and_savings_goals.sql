-- Labels, tracking switches and savings goals (paid plans).
--
-- A label groups cards, bank accounts and loans by who they belong to ("Me",
-- "Spouse", "Kids", "Family"), so someone can follow their family's money too and
-- filter the dashboard to one person. Each Koshly account (one per country) has
-- its own labels.
CREATE TABLE item_label (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     VARCHAR(128) NOT NULL REFERENCES app_user (firebase_uid) ON DELETE CASCADE,
    name        VARCHAR(30)  NOT NULL,
    color       VARCHAR(7)   NOT NULL CHECK (color ~ '^#[0-9A-Fa-f]{6}$'),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- No two labels with the same name (ignoring capitals) for one person.
CREATE UNIQUE INDEX item_label_user_name ON item_label (user_id, lower(name));

-- On each card, bank account and loan:
--   label_id        who it belongs to (deleting the label leaves the item without one)
--   track_expenses  include its spending in "Card spending" and spending totals (cards, bank accounts)
--   track_savings   count its balance toward savings goals (bank accounts)
-- Both switches start on, so nothing changes for existing items.
ALTER TABLE account
    ADD COLUMN label_id       UUID    REFERENCES item_label (id) ON DELETE SET NULL,
    ADD COLUMN track_expenses BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN track_savings  BOOLEAN NOT NULL DEFAULT true;

-- A savings goal: an amount to reach, optionally by a date, measured by the balances
-- of the bank accounts chosen for it (savings_goal_account).
CREATE TABLE savings_goal (
    id             UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        VARCHAR(128)  NOT NULL REFERENCES app_user (firebase_uid) ON DELETE CASCADE,
    name           VARCHAR(40)   NOT NULL,
    target_amount  NUMERIC(12,2) NOT NULL CHECK (target_amount > 0),
    currency       VARCHAR(3)    NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    target_date    DATE,
    label_id       UUID          REFERENCES item_label (id) ON DELETE SET NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX savings_goal_user ON savings_goal (user_id);

-- Which accounts count toward a goal. Deleting either side removes the row.
CREATE TABLE savings_goal_account (
    goal_id     UUID NOT NULL REFERENCES savings_goal (id) ON DELETE CASCADE,
    account_id  UUID NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    PRIMARY KEY (goal_id, account_id)
);
