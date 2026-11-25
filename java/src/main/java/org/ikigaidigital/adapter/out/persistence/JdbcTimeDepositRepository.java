package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.ikigaidigital.application.port.out.TimeDepositQueries;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Keyset reads ({@code id > afterId ORDER BY id}), one extra query per page for withdrawals and
 * a single JDBC batch for balance updates, so neither use case loads the whole table or issues N+1 queries.
 */
@Repository
class JdbcTimeDepositRepository implements TimeDepositRepository, TimeDepositQueries {

    private static final String SELECT_DEPOSITS_AFTER = """
            SELECT id, plan_type, balance, days
            FROM time_deposits
            WHERE id > :afterId
            ORDER BY id
            LIMIT :limit
            """;

    private static final String UPDATE_BALANCE = "UPDATE time_deposits SET balance = :balance WHERE id = :id";

    private static final String SELECT_WITHDRAWALS_OF_DEPOSITS = """
            SELECT id, time_deposit_id, amount, date
            FROM withdrawals
            WHERE time_deposit_id = ANY(:depositIds)
            ORDER BY time_deposit_id, id
            """;

    private static final int CENTS_SCALE = 2;

    private final NamedParameterJdbcTemplate jdbc;

    JdbcTimeDepositRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
        return jdbc.query(SELECT_DEPOSITS_AFTER, pageParameters(afterId, limit), (rs, rowNum) -> new TimeDeposit(
                rs.getInt("id"),
                rs.getString("plan_type"),
                rs.getBigDecimal("balance").doubleValue(),
                rs.getInt("days")));
    }

    @Override
    public void saveBalances(List<TimeDeposit> deposits) {
        if (deposits.isEmpty()) {
            return;
        }
        SqlParameterSource[] updates = deposits.stream()
                .map(deposit -> new MapSqlParameterSource()
                        .addValue("id", deposit.getId())
                        .addValue("balance", toCents(deposit.getBalance())))
                .toArray(SqlParameterSource[]::new);
        // Update counts are deliberately not checked. The application never deletes deposits, and a deposit
        // removed by someone else between reading and writing has nothing left to accrue interest on, so
        // skipping it is the correct outcome; failing would roll back the whole chunk for no benefit.
        jdbc.batchUpdate(UPDATE_BALANCE, updates);
    }

    @Override
    public List<TimeDepositView> findPageAfter(int afterId, int limit) {
        List<DepositRow> deposits = jdbc.query(SELECT_DEPOSITS_AFTER, pageParameters(afterId, limit),
                (rs, rowNum) -> new DepositRow(
                        rs.getInt("id"),
                        rs.getString("plan_type"),
                        rs.getBigDecimal("balance"),
                        rs.getInt("days")));
        if (deposits.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<WithdrawalView>> withdrawalsByDeposit = withdrawalsOf(deposits);
        return deposits.stream()
                .map(deposit -> new TimeDepositView(deposit.id(), deposit.planType(), deposit.balance(), deposit.days(),
                        withdrawalsByDeposit.getOrDefault(deposit.id(), List.of())))
                .toList();
    }

    private Map<Integer, List<WithdrawalView>> withdrawalsOf(List<DepositRow> deposits) {
        Integer[] depositIds = deposits.stream().map(DepositRow::id).toArray(Integer[]::new);
        List<WithdrawalRow> rows = jdbc.query(SELECT_WITHDRAWALS_OF_DEPOSITS,
                new MapSqlParameterSource("depositIds", depositIds),
                (rs, rowNum) -> new WithdrawalRow(
                        rs.getInt("time_deposit_id"),
                        new WithdrawalView(rs.getInt("id"), rs.getBigDecimal("amount"), rs.getObject("date", LocalDate.class))));
        return rows.stream().collect(Collectors.groupingBy(WithdrawalRow::depositId, LinkedHashMap::new,
                Collectors.mapping(WithdrawalRow::withdrawal, Collectors.toList())));
    }

    private static MapSqlParameterSource pageParameters(int afterId, int limit) {
        return new MapSqlParameterSource()
                .addValue("afterId", afterId)
                .addValue("limit", limit);
    }

    /**
     * The calculator works with doubles; interest is already rounded to cents, so rounding here only drops
     * binary noise (e.g. 6.029999999999999 -> 6.03) before storing into NUMERIC(19,2).
     * PostgreSQL would round the same way on assignment to that column; the rounding is kept explicit so the
     * "balances are stored in cents, half up" rule lives in code rather than only in the column definition.
     */
    private static BigDecimal toCents(double amount) {
        return BigDecimal.valueOf(amount).setScale(CENTS_SCALE, RoundingMode.HALF_UP);
    }

    private record DepositRow(int id, String planType, BigDecimal balance, int days) {
    }

    private record WithdrawalRow(int depositId, WithdrawalView withdrawal) {
    }
}
