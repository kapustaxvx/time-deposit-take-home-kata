-- Load a large synthetic dataset for the scalability measurement (README, "Scalability (measured)").
-- WIPES time_deposits, withdrawals and balance_update_runs of the database it runs against: local use only.
--
--   docker compose exec -T postgres psql -U time_deposit -d time_deposit -v n=1000000 < perf/load-data.sql
--
-- :n deposits; deposit id gets id % 5 withdrawals (0-4, about 2n in total).

\set ON_ERROR_STOP on
\timing on

TRUNCATE withdrawals, time_deposits, balance_update_runs;

-- Every hundredth deposit has an unknown plan (no interest); days cover the 30/45/365 boundaries.
INSERT INTO time_deposits (id, plan_type, days, balance)
SELECT id,
       CASE WHEN id % 100 = 0 THEN 'gold'
            ELSE (ARRAY['basic', 'student', 'premium'])[id % 3 + 1] END,
       1 + (id::bigint * 7919) % 730, -- bigint: id * 7919 overflows INTEGER above ~271k
       1000 + (id % 100000) / 100.0
FROM generate_series(1, :n) AS id;

-- Withdrawal id = deposit id * 5 + k keeps ids unique and within INTEGER for n up to 400M.
INSERT INTO withdrawals (id, time_deposit_id, amount, date)
SELECT d.id * 5 + k,
       d.id,
       10 + (d.id * k) % 9000 / 100.0,
       DATE '2026-01-01' + (d.id + k) % 300
FROM generate_series(1, :n) AS d(id)
CROSS JOIN LATERAL generate_series(1, d.id % 5) AS k;

-- Keep identity generation ahead of the explicit ids.
SELECT setval(pg_get_serial_sequence('time_deposits', 'id'), (SELECT max(id) FROM time_deposits));
SELECT setval(pg_get_serial_sequence('withdrawals', 'id'), (SELECT max(id) FROM withdrawals));

VACUUM ANALYZE time_deposits;
VACUUM ANALYZE withdrawals;

SELECT (SELECT count(*) FROM time_deposits) AS deposits,
       (SELECT count(*) FROM withdrawals)   AS withdrawals,
       pg_size_pretty(pg_total_relation_size('time_deposits') + pg_total_relation_size('withdrawals')) AS size;
