-- Local demo data only (profile "local"). Repeatable so it never interferes with schema version numbers;
-- explicit ids with ON CONFLICT keep it idempotent and leave balances updated by the API untouched.
INSERT INTO time_deposits (id, plan_type, days, balance) VALUES
    (1, 'basic',   30,  1000.00),    -- last day without interest
    (2, 'basic',   31,  1000.00),    -- first day with interest
    (3, 'student', 365, 1000.00),    -- last day with student interest
    (4, 'student', 366, 1000.00),    -- student plan after one year: no interest
    (5, 'premium', 45,  1000.00),    -- premium before interest starts
    (6, 'premium', 46,  1000.00),    -- premium interest has started
    (7, 'basic',   45,  1234567.00), -- example from the original test
    (8, 'gold',    100, 500.00)      -- unknown plan type: no interest
ON CONFLICT (id) DO NOTHING;

INSERT INTO withdrawals (id, time_deposit_id, amount, date) VALUES
    (1, 2, 100.00, DATE '2026-01-15'),
    (2, 6, 50.00,  DATE '2026-02-01'),
    (3, 6, 25.50,  DATE '2026-03-10')
ON CONFLICT (id) DO NOTHING;

-- Explicit ids do not advance identity generation; move it past them so inserts without an id do not collide.
SELECT setval(pg_get_serial_sequence('time_deposits', 'id'), (SELECT max(id) FROM time_deposits));
SELECT setval(pg_get_serial_sequence('withdrawals', 'id'), (SELECT max(id) FROM withdrawals));
