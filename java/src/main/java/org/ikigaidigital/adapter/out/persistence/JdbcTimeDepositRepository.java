package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.ikigaidigital.application.port.out.TimeDepositQueries;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
 * a single UPDATE statement per chunk of balances, so neither use case loads the whole table or issues N+1 queries.
 * <p>
 * The balance update joins the chunk as {@code unnest} arrays instead of a JDBC batch of one UPDATE per row:
 * on 1M deposits that took the update from about 22 s to about 6 s at the same chunk size (README, "Scalability (measured)").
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

    // Accrual locks the chunk when reading it: the UPDATE writes absolute balances, so a change by another writer
    // between this read and that write would otherwise be overwritten. Listing reads without locks.
    private static final String SELECT_DEPOSITS_AFTER_FOR_UPDATE = SELECT_DEPOSITS_AFTER + "FOR UPDATE\n";

    // One statement per chunk: the ids and balances arrive as two parallel arrays. Balances are sent as text
    // and cast to numeric, so they stay exact decimals end to end.
    private static final String UPDATE_BALANCES = """
            UPDATE time_deposits AS t
            SET balance = v.balance
            FROM unnest(:ids, CAST(:balances AS numeric[])) AS v(id, balance)
            WHERE t.id = v.id
            """;

    // Assumption: a deposit has few withdrawals. The page bounds the deposits, not their withdrawals, which are
    // returned in full as the README schema asks; a deposit with very many would need paging of its own.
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
        return jdbc.query(SELECT_DEPOSITS_AFTER_FOR_UPDATE, pageParameters(afterId, limit), (rs, rowNum) -> new TimeDeposit(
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
        Integer[] ids = deposits.stream().map(TimeDeposit::getId).toArray(Integer[]::new);
        String[] balances = deposits.stream().map(deposit -> toCents(deposit.getBalance()).toPlainString())
                .toArray(String[]::new);
        // The update count is deliberately not checked. The application never deletes deposits, and a deposit
        // removed by someone else between reading and writing has nothing left to accrue interest on, so
        // skipping it is the correct outcome; failing would roll back the whole chunk for no benefit.
        jdbc.update(UPDATE_BALANCES, new MapSqlParameterSource().addValue("ids", ids).addValue("balances", balances));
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
