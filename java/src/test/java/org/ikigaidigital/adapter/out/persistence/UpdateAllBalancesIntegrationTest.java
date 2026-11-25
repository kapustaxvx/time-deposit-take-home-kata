package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.adapter.out.persistence.QueryCountingConfiguration.QueryCounter;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.ikigaidigital.application.service.UpdateAllBalancesService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

// Same annotations as JdbcTimeDepositRepositoryTest, so both share one cached context and container.
@SpringBootTest(classes = TimeDepositApplication.class)
@Import({PostgresTestcontainersConfiguration.class, QueryCountingConfiguration.class})
class UpdateAllBalancesIntegrationTest {

    private static final int CHUNK_SIZE = 3;

    @Autowired
    private TimeDepositRepository repository;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private TimeDepositCalculator calculator;

    @Autowired
    private UpdateAllBalancesUseCase configuredUseCase;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QueryCounter queryCounter;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE withdrawals, time_deposits");
    }

    @Test
    void updatesEveryDepositExactlyOnceAcrossChunks() {
        // Chunks of 3: every chunk holds a deposit that earns interest, so a skipped chunk is visible.
        insertDeposit(1, "basic", 31, "1000.00");
        insertDeposit(2, "student", 31, "1000.00");
        insertDeposit(3, "premium", 45, "1000.00");
        insertDeposit(4, "premium", 46, "1000.00");
        insertDeposit(5, "student", 366, "1000.00");
        insertDeposit(6, "unknown", 31, "1000.00");
        insertDeposit(7, "basic", 31, "1000.00");

        service(repository).updateAllBalances();

        assertThat(storedBalances()).containsExactly(
                entry(1, new BigDecimal("1000.83")),
                entry(2, new BigDecimal("1002.50")),
                entry(3, new BigDecimal("1000.00")),
                entry(4, new BigDecimal("1004.17")),
                entry(5, new BigDecimal("1000.00")),
                entry(6, new BigDecimal("1000.00")),
                entry(7, new BigDecimal("1000.83")));
    }

    // Per chunk: one SELECT and one batch UPDATE. A full last chunk needs one more, empty SELECT.
    @ParameterizedTest
    @CsvSource({
            "7, 6", // chunks of 3, 3, 1
            "6, 5"  // chunks of 3, 3, then an empty read
    })
    void readsAndWritesInBoundedChunks(int deposits, int expectedQueries) {
        for (int id = 1; id <= deposits; id++) {
            insertDeposit(id, "basic", 31, "1000.00");
        }
        queryCounter.reset();

        service(repository).updateAllBalances();

        assertThat(queryCounter.count()).isEqualTo(expectedQueries);
    }

    @Test
    void failureInsideChunkRollsBackWholeChunk() {
        for (int id = 1; id <= 6; id++) {
            insertDeposit(id, "basic", 31, "1000.00");
        }
        RuntimeException failure = new IllegalStateException("simulated failure after saving the second chunk");

        assertThatThrownBy(() -> service(new FailingAfterSave(repository, 2, failure)).updateAllBalances())
                .isSameAs(failure);

        // The first chunk was committed before the failure: the known gap closed by TEST-11.
        assertThat(storedBalances()).containsExactly(
                entry(1, new BigDecimal("1000.83")),
                entry(2, new BigDecimal("1000.83")),
                entry(3, new BigDecimal("1000.83")),
                entry(4, new BigDecimal("1000.00")),
                entry(5, new BigDecimal("1000.00")),
                entry(6, new BigDecimal("1000.00")));
    }

    @Test
    void configuredUseCaseUpdatesBalances() {
        insertDeposit(1, "basic", 31, "1000.00");
        insertDeposit(2, "premium", 46, "1000.00");

        configuredUseCase.updateAllBalances();

        assertThat(storedBalances()).containsExactly(
                entry(1, new BigDecimal("1000.83")),
                entry(2, new BigDecimal("1004.17")));
    }

    private UpdateAllBalancesService service(TimeDepositRepository deposits) {
        return new UpdateAllBalancesService(deposits, transactionRunner, calculator, CHUNK_SIZE);
    }

    private void insertDeposit(int id, String planType, int days, String balance) {
        jdbcTemplate.update("INSERT INTO time_deposits (id, plan_type, days, balance) VALUES (?, ?, ?, ?)",
                id, planType, days, new BigDecimal(balance));
    }

    private Map<Integer, BigDecimal> storedBalances() {
        Map<Integer, BigDecimal> balances = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT id, balance FROM time_deposits ORDER BY id",
                rs -> {
                    balances.put(rs.getInt("id"), rs.getBigDecimal("balance"));
                });
        return balances;
    }

    /** Real repository that throws right after the n-th successful save, inside the chunk's transaction. */
    private static class FailingAfterSave implements TimeDepositRepository {

        private final TimeDepositRepository delegate;
        private final int failingSave;
        private final RuntimeException failure;
        private int saves;

        FailingAfterSave(TimeDepositRepository delegate, int failingSave, RuntimeException failure) {
            this.delegate = delegate;
            this.failingSave = failingSave;
            this.failure = failure;
        }

        @Override
        public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
            return delegate.findChunkAfter(afterId, limit);
        }

        @Override
        public void saveBalances(List<TimeDeposit> deposits) {
            delegate.saveBalances(deposits);
            if (++saves == failingSave) {
                throw failure;
            }
        }
    }
}
