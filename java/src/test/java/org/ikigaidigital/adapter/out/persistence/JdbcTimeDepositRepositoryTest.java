package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.adapter.out.persistence.QueryCountingConfiguration.QueryCounter;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.ikigaidigital.application.port.out.TimeDepositQueries;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = TimeDepositApplication.class)
@Import({PostgresTestcontainersConfiguration.class, QueryCountingConfiguration.class})
class JdbcTimeDepositRepositoryTest {

    @Autowired
    private TimeDepositRepository repository;

    @Autowired
    private TimeDepositQueries queries;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QueryCounter queryCounter;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE withdrawals, time_deposits");
    }

    @Nested
    class Accrual {

        @Test
        void readsDepositForAccrual() {
            insertDeposit(10, "basic", 30, "1234.56");

            List<TimeDeposit> chunk = repository.findChunkAfter(0, 10);

            assertThat(chunk).singleElement().satisfies(deposit -> {
                assertThat(deposit.getId()).isEqualTo(10);
                assertThat(deposit.getPlanType()).isEqualTo("basic");
                assertThat(deposit.getBalance()).isEqualTo(1234.56);
                assertThat(deposit.getDays()).isEqualTo(30);
            });
        }

        @Test
        void readsChunksAfterGivenIdInIdOrder() {
            for (int id : new int[]{50, 10, 40, 20, 30}) {
                insertDeposit(id, "basic", 31, "1000.00");
            }

            assertThat(idsOf(repository.findChunkAfter(0, 2))).containsExactly(10, 20);
            assertThat(idsOf(repository.findChunkAfter(20, 2))).containsExactly(30, 40);
            assertThat(idsOf(repository.findChunkAfter(40, 2))).containsExactly(50);
            assertThat(repository.findChunkAfter(50, 2)).isEmpty();
        }

        @Test
        void savesBalancesRoundedToCentsInOneStatement() {
            insertDeposit(1, "basic", 31, "0.00");
            insertDeposit(2, "basic", 31, "0.00");
            insertDeposit(3, "basic", 31, "0.00");
            queryCounter.reset();

            repository.saveBalances(List.of(
                    new TimeDeposit(1, "basic", 6.029999999999999, 31),
                    new TimeDeposit(2, "basic", 1000.83, 31),
                    new TimeDeposit(3, "basic", 2.5, 31)));

            assertThat(queryCounter.count()).isEqualTo(1);
            assertThat(storedBalances()).containsExactly(
                    Map.entry(1, new BigDecimal("6.03")),
                    Map.entry(2, new BigDecimal("1000.83")),
                    Map.entry(3, new BigDecimal("2.50")));
        }

        @Test
        void saveBalancesChangesOnlyBalanceOfGivenDeposits() {
            insertDeposit(1, "premium", 46, "1000.00");
            insertDeposit(2, "student", 31, "500.00");

            repository.saveBalances(List.of(new TimeDeposit(1, "basic", 1004.17, 999)));

            assertThat(jdbcTemplate.queryForList("SELECT id, plan_type, days, balance FROM time_deposits ORDER BY id"))
                    .containsExactly(
                            Map.of("id", 1, "plan_type", "premium", "days", 46, "balance", new BigDecimal("1004.17")),
                            Map.of("id", 2, "plan_type", "student", "days", 31, "balance", new BigDecimal("500.00")));
        }
    }

    @Nested
    class Listing {

        @BeforeEach
        void depositsWithZeroOneAndManyWithdrawals() {
            insertDeposit(1, "basic", 30, "1000.00");
            insertDeposit(2, "student", 31, "2000.00");
            insertDeposit(3, "premium", 46, "3000.00");
            insertWithdrawal(10, 2, "100.00", "2026-01-15");
            insertWithdrawal(22, 3, "30.00", "2026-03-01");
            insertWithdrawal(20, 3, "10.00", "2026-01-01");
            insertWithdrawal(21, 3, "20.00", "2026-02-01");
            queryCounter.reset();
        }

        @Test
        void readsPageWithWithdrawalsInTwoQueries() {
            List<TimeDepositView> page = queries.findPageAfter(0, 10);

            assertThat(queryCounter.count()).isEqualTo(2);
            assertThat(page).containsExactly(
                    new TimeDepositView(1, "basic", new BigDecimal("1000.00"), 30, List.of()),
                    new TimeDepositView(2, "student", new BigDecimal("2000.00"), 31, List.of(
                            withdrawal(10, "100.00", "2026-01-15"))),
                    new TimeDepositView(3, "premium", new BigDecimal("3000.00"), 46, List.of(
                            withdrawal(20, "10.00", "2026-01-01"),
                            withdrawal(21, "20.00", "2026-02-01"),
                            withdrawal(22, "30.00", "2026-03-01"))));
        }

        @Test
        void readsPageAfterGivenId() {
            List<TimeDepositView> page = queries.findPageAfter(1, 10);

            assertThat(page).extracting(TimeDepositView::id).containsExactly(2, 3);
            assertThat(page.get(0).withdrawals()).extracting(WithdrawalView::id).containsExactly(10);
        }

        @Test
        void pagesByDepositsNotByWithdrawalRows() {
            // A JOIN with LIMIT would count withdrawal rows and cut deposit 3's withdrawals or shift the page.
            List<TimeDepositView> firstPage = queries.findPageAfter(0, 2);
            List<TimeDepositView> nextPage = queries.findPageAfter(firstPage.get(firstPage.size() - 1).id(), 2);

            assertThat(firstPage).extracting(TimeDepositView::id).containsExactly(1, 2);
            assertThat(firstPage.get(1).withdrawals()).extracting(WithdrawalView::id).containsExactly(10);
            assertThat(nextPage).extracting(TimeDepositView::id).containsExactly(3);
            assertThat(nextPage.get(0).withdrawals()).extracting(WithdrawalView::id).containsExactly(20, 21, 22);
        }

        @Test
        void emptyPageNeedsSingleQuery() {
            assertThat(queries.findPageAfter(100, 10)).isEmpty();
            assertThat(queryCounter.count()).isEqualTo(1);
        }
    }

    private void insertDeposit(int id, String planType, int days, String balance) {
        jdbcTemplate.update("INSERT INTO time_deposits (id, plan_type, days, balance) VALUES (?, ?, ?, ?)",
                id, planType, days, new BigDecimal(balance));
    }

    private void insertWithdrawal(int id, int depositId, String amount, String date) {
        jdbcTemplate.update("INSERT INTO withdrawals (id, time_deposit_id, amount, date) VALUES (?, ?, ?, ?)",
                id, depositId, new BigDecimal(amount), LocalDate.parse(date));
    }

    private List<Map.Entry<Integer, BigDecimal>> storedBalances() {
        return jdbcTemplate.query("SELECT id, balance FROM time_deposits ORDER BY id",
                (rs, rowNum) -> Map.entry(rs.getInt("id"), rs.getBigDecimal("balance")));
    }

    private static List<Integer> idsOf(List<TimeDeposit> deposits) {
        return deposits.stream().map(TimeDeposit::getId).toList();
    }

    private static WithdrawalView withdrawal(int id, String amount, String date) {
        return new WithdrawalView(id, new BigDecimal(amount), LocalDate.parse(date));
    }
}
