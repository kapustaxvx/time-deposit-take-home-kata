-- One row per accrual period (calendar month, UTC). Guards against applying interest twice in a month,
-- lets an interrupted run resume, and its row lock serialises overlapping runs chunk by chunk.
CREATE TABLE balance_update_runs (
    period            DATE        PRIMARY KEY, -- first day of the month interest is applied for
    status            TEXT        NOT NULL CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    last_processed_id INTEGER     NOT NULL DEFAULT 0, -- deposit ids start at 1, so 0 means nothing processed yet
    started_at        TIMESTAMPTZ NOT NULL,
    finished_at       TIMESTAMPTZ
);
