package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.application.port.out.BalanceUpdateRun;
import org.ikigaidigital.application.port.out.BalanceUpdateRuns;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Run tracking on {@code balance_update_runs}; transactions belong to the caller. */
@Repository
class JdbcBalanceUpdateRuns implements BalanceUpdateRuns {

    private static final String IN_PROGRESS = "IN_PROGRESS";
    private static final String COMPLETED = "COMPLETED";

    // ON CONFLICT DO NOTHING: two first calls of a month may race; the loser waits for the winner's commit
    // and then leaves its row, including the checkpoint, untouched.
    private static final String INSERT_IF_ABSENT = """
            INSERT INTO balance_update_runs (period, status, started_at)
            VALUES (:period, :status, :startedAt)
            ON CONFLICT (period) DO NOTHING
            """;

    private static final String SELECT_FOR_UPDATE = """
            SELECT last_processed_id, status
            FROM balance_update_runs
            WHERE period = :period
            FOR UPDATE
            """;

    private static final String UPDATE_CHECKPOINT =
            "UPDATE balance_update_runs SET last_processed_id = :lastProcessedId WHERE period = :period";

    private static final String UPDATE_COMPLETED =
            "UPDATE balance_update_runs SET status = :status, finished_at = :finishedAt WHERE period = :period";

    private final NamedParameterJdbcTemplate jdbc;

    JdbcBalanceUpdateRuns(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void startIfAbsent(LocalDate period, Instant startedAt) {
        jdbc.update(INSERT_IF_ABSENT, new MapSqlParameterSource()
                .addValue("period", period)
                .addValue("status", IN_PROGRESS)
                .addValue("startedAt", toTimestamp(startedAt)));
    }

    /** A missing row means startIfAbsent was not called first; queryForObject then fails loudly. */
    @Override
    public BalanceUpdateRun lockForUpdate(LocalDate period) {
        return jdbc.queryForObject(SELECT_FOR_UPDATE, new MapSqlParameterSource("period", period),
                (rs, rowNum) -> new BalanceUpdateRun(
                        rs.getInt("last_processed_id"),
                        COMPLETED.equals(rs.getString("status"))));
    }

    @Override
    public void saveCheckpoint(LocalDate period, int lastProcessedId) {
        jdbc.update(UPDATE_CHECKPOINT, new MapSqlParameterSource()
                .addValue("period", period)
                .addValue("lastProcessedId", lastProcessedId));
    }

    @Override
    public void complete(LocalDate period, Instant finishedAt) {
        jdbc.update(UPDATE_COMPLETED, new MapSqlParameterSource()
                .addValue("period", period)
                .addValue("status", COMPLETED)
                .addValue("finishedAt", toTimestamp(finishedAt)));
    }

    /** The PostgreSQL driver does not accept {@link Instant}; OffsetDateTime maps to TIMESTAMPTZ. */
    private static OffsetDateTime toTimestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
