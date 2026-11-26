package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.adapter.out.persistence.QueryCountingConfiguration.QueryCounter;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.ikigaidigital.application.port.in.GetTimeDepositsUseCase;
import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

// Same annotations as JdbcTimeDepositRepositoryTest, so both share one cached context and container.
@SpringBootTest(classes = TimeDepositApplication.class)
@Import({PostgresTestcontainersConfiguration.class, QueryCountingConfiguration.class})
class GetTimeDepositsIntegrationTest {

    @Autowired
    private GetTimeDepositsUseCase useCase;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QueryCounter queryCounter;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE withdrawals, time_deposits");
    }

    // Per non-empty page: deposits and their withdrawals. An empty last page needs the deposit query only.
    @ParameterizedTest
    @CsvSource({
            "5, 2, 6", // pages of 2, 2, 1
            "4, 2, 5"  // pages of 2, 2, then an empty page
    })
    void pagingThroughAllDepositsReadsEachOnceWithItsWithdrawals(int deposits, int limit, int expectedQueries) {
        for (int id = 1; id <= deposits; id++) {
            insertDeposit(id);
        }
        insertWithdrawal(10, 2, "100.00");
        insertWithdrawal(22, 3, "30.00");
        insertWithdrawal(20, 3, "10.00");
        insertWithdrawal(21, 3, "20.00");
        queryCounter.reset();

        List<TimeDepositView> all = readAllPages(limit);

        assertThat(queryCounter.count()).isEqualTo(expectedQueries);
        assertThat(all).extracting(TimeDepositView::id)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, deposits).boxed().toList());
        assertThat(all.get(0).withdrawals()).isEmpty();
        assertThat(all.get(1).withdrawals()).extracting(WithdrawalView::id).containsExactly(10);
        assertThat(all.get(2).withdrawals()).extracting(WithdrawalView::id).containsExactly(20, 21, 22);
    }

    @Test
    void withoutLimitReturnsConfiguredDefaultPageSize() {
        insertDeposits(101);

        List<TimeDepositView> page = useCase.getTimeDeposits(0, OptionalInt.empty());

        assertThat(page).hasSize(100);
        assertThat(page.get(99).id()).isEqualTo(100);
    }

    @Test
    void acceptsConfiguredMaximumAndRejectsLargerLimit() {
        insertDeposits(3);

        assertThat(useCase.getTimeDeposits(0, OptionalInt.of(1000))).hasSize(3);
        assertThatIllegalArgumentException().isThrownBy(() -> useCase.getTimeDeposits(0, OptionalInt.of(1001)));
    }

    private List<TimeDepositView> readAllPages(int limit) {
        List<TimeDepositView> all = new ArrayList<>();
        int afterId = 0;
        List<TimeDepositView> page;
        int pages = 0;
        do {
            // A cursor that does not advance would page forever; the test data needs at most 3 pages.
            assertThat(++pages).as("pages read").isLessThanOrEqualTo(3);
            page = useCase.getTimeDeposits(afterId, OptionalInt.of(limit));
            all.addAll(page);
            if (!page.isEmpty()) {
                afterId = page.get(page.size() - 1).id();
            }
        } while (page.size() == limit);
        return all;
    }

    private void insertDeposit(int id) {
        jdbcTemplate.update("INSERT INTO time_deposits (id, plan_type, days, balance) VALUES (?, 'basic', 31, 1000.00)", id);
    }

    private void insertDeposits(int count) {
        jdbcTemplate.update("""
                INSERT INTO time_deposits (id, plan_type, days, balance)
                SELECT g, 'basic', 31, 1000.00 FROM generate_series(1, ?) g
                """, count);
    }

    private void insertWithdrawal(int id, int depositId, String amount) {
        jdbcTemplate.update("INSERT INTO withdrawals (id, time_deposit_id, amount, date) VALUES (?, ?, ?, DATE '2026-01-15')",
                id, depositId, new BigDecimal(amount));
    }
}
