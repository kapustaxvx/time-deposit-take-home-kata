package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.adapter.out.persistence.QueryCountingConfiguration.QueryCounter;
import org.ikigaidigital.application.port.out.BalanceUpdateRuns;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.ikigaidigital.application.service.UpdateAllBalancesService;
import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

// Same annotations as JdbcTimeDepositRepositoryTest, so both share one cached context and container.
@SpringBootTest(classes = TimeDepositApplication.class)
@Import({PostgresTestcontainersConfiguration.class, QueryCountingConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class UpdateAllBalancesIntegrationTest {

    private static final int CHUNK_SIZE = 3;
    private static final Clock NOVEMBER = Clock.fixed(Instant.parse("2026-11-15T12:00:00Z"), ZoneOffset.UTC);
    private static final long TIMEOUT_SECONDS = 10;

    @Autowired
    private TimeDepositRepository repository;

    @Autowired
    private BalanceUpdateRuns runs;

    @Autowired
    private TransactionRunner transactionRunner;

    @Autowired
    private TimeDepositCalculator calculator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QueryCounter queryCounter;

    // Runs are tracked per month; without clearing them a second test in the same month would be a no-op.
    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE withdrawals, time_deposits, balance_update_runs");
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

    // One INSERT to start the run. Per chunk: lock the run, SELECT, one UPDATE, checkpoint;
    // the last chunk also completes the run. An empty last chunk is lock, SELECT and complete only.
    @ParameterizedTest
    @CsvSource({
            "7, 14", // 1 + chunks of 3 (4), 3 (4), 1 (5)
            "6, 12"  // 1 + chunks of 3 (4), 3 (4), then an empty read (3)
    })
    void readsAndWritesInBoundedChunks(int deposits, int expectedQueries) {
        insertBasicDeposits(deposits);
        queryCounter.reset();

        service(repository).updateAllBalances();

        assertThat(queryCounter.count()).isEqualTo(expectedQueries);
    }

    @Test
    void failureInsideChunkRollsBackWholeChunk() {
        insertBasicDeposits(6);
        RuntimeException failure = new IllegalStateException("simulated failure after saving the second chunk");

        assertThatThrownBy(() -> service(new FailingAfterSave(repository, 2, failure)).updateAllBalances())
                .isSameAs(failure);

        assertThat(storedBalances()).containsExactly(
                entry(1, new BigDecimal("1000.83")),
                entry(2, new BigDecimal("1000.83")),
                entry(3, new BigDecimal("1000.83")),
                entry(4, new BigDecimal("1000.00")),
                entry(5, new BigDecimal("1000.00")),
                entry(6, new BigDecimal("1000.00")));
        assertThat(storedRun()).isEqualTo(Map.of("status", "IN_PROGRESS", "last_processed_id", 3));
    }

    @Test
    void callAfterFailureResumesAfterLastCommittedChunk() {
        insertBasicDeposits(6);
        RuntimeException failure = new IllegalStateException("simulated failure after saving the second chunk");
        assertThatThrownBy(() -> service(new FailingAfterSave(repository, 2, failure)).updateAllBalances())
                .isSameAs(failure);

        service(repository).updateAllBalances();

        assertThat(storedBalances()).hasSize(6).allSatisfy((id, balance) ->
                assertThat(balance).isEqualTo(new BigDecimal("1000.83")));
        assertThat(storedRun()).isEqualTo(Map.of("status", "COMPLETED", "last_processed_id", 6));
    }

    @Test
    void completedPeriodIsNotProcessedAgain() {
        insertBasicDeposits(7);
        UpdateAllBalancesService service = service(repository);
        service.updateAllBalances();
        // Created after the period's run completed: earns interest from the next period.
        insertDeposit(8, "basic", 31, "1000.00");
        queryCounter.reset();

        service.updateAllBalances();

        // Start (no-op INSERT) and the lock that finds the run completed; no deposit is read.
        assertThat(queryCounter.count()).isEqualTo(2);
        assertThat(storedBalances()).hasSize(8)
                .containsEntry(7, new BigDecimal("1000.83"))
                .containsEntry(8, new BigDecimal("1000.00"));
    }

    // Logs go through System.Logger; asserting on the console output also checks they reach the application's log.
    @Test
    void logsStartAndCompletionOfARun(CapturedOutput output) {
        insertBasicDeposits(7);

        service(repository).updateAllBalances();

        assertThat(output).containsPattern("INFO .*Interest run for 2026-11: starting")
                .containsPattern("Interest run for 2026-11: complete, 7 deposits processed by this call in \\d+ ms");
    }

    @Test
    void logsThatACompletedPeriodHasNothingToDo(CapturedOutput output) {
        insertBasicDeposits(1);
        UpdateAllBalancesService service = service(repository);
        service.updateAllBalances();

        service.updateAllBalances();

        assertThat(output).contains("Interest run for 2026-11: already complete, nothing to do");
    }

    @Test
    void logsWhereAFailedRunStoppedAndWhereTheNextOneContinues(CapturedOutput output) {
        insertBasicDeposits(6);
        RuntimeException failure = new IllegalStateException("simulated failure after saving the second chunk");
        assertThatThrownBy(() -> service(new FailingAfterSave(repository, 2, failure)).updateAllBalances())
                .isSameAs(failure);

        service(repository).updateAllBalances();

        assertThat(output).containsPattern("WARN .*Interest run for 2026-11: stopped after 3 deposits processed by this"
                        + " call; the next call resumes from the last committed chunk:"
                        + " java.lang.IllegalStateException: simulated failure after saving the second chunk")
                .contains("Interest run for 2026-11: continuing after deposit id 3")
                .containsPattern("Interest run for 2026-11: complete, 3 deposits processed by this call in \\d+ ms");
    }

    /**
     * The first call pauses inside its first chunk transaction, holding the run's row lock, until the second
     * call is seen waiting for a lock. Counting saves per deposit matters: two calls that both process a chunk
     * would compute the same balance from the same starting value, so balances alone could hide it.
     */
    @Test
    void concurrentCallsProcessEveryDepositOnce() throws Exception {
        insertBasicDeposits(7);
        CountDownLatch firstChunkSaved = new CountDownLatch(1);
        CountDownLatch releaseFirstChunk = new CountDownLatch(1);
        CountingSaves deposits = new CountingSaves(repository, () -> {
            firstChunkSaved.countDown();
            await(releaseFirstChunk);
        });
        UpdateAllBalancesService service = service(deposits);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = threads.submit(service::updateAllBalances);
            await(firstChunkSaved);
            Future<?> second = threads.submit(service::updateAllBalances);
            awaitSessionWaitingForLock();
            releaseFirstChunk.countDown();

            first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            threads.shutdownNow();
        }

        assertThat(deposits.savesPerDeposit())
                .containsOnlyKeys(1, 2, 3, 4, 5, 6, 7)
                .allSatisfy((id, saves) -> assertThat(saves).as("saves of deposit %d", id).isEqualTo(1));
        assertThat(storedBalances()).allSatisfy((id, balance) ->
                assertThat(balance).isEqualTo(new BigDecimal("1000.83")));
        assertThat(storedRun()).isEqualTo(Map.of("status", "COMPLETED", "last_processed_id", 7));
    }

    /**
     * Another writer changes a balance after the chunk was read and before it is written. Its change must not be
     * overwritten: the chunk's rows are locked when read, so the writer waits and applies its change on top.
     * The hook continues as soon as the writer either waits for a lock or has finished: without the lock it
     * finishes first and the chunk's write would overwrite it.
     */
    @Test
    void concurrentBalanceChangeDuringChunkIsNotLost() throws Exception {
        insertBasicDeposits(1);
        ExecutorService writer = Executors.newSingleThreadExecutor();
        try {
            AtomicReference<Future<?>> withdrawal = new AtomicReference<>();
            TimeDepositRepository deposits = new AfterFirstRead(repository, () -> {
                withdrawal.set(writer.submit(() ->
                        jdbcTemplate.update("UPDATE time_deposits SET balance = balance - 100 WHERE id = 1")));
                awaitWaitingForLockOrDone(withdrawal.get());
            });

            service(deposits).updateAllBalances();
            withdrawal.get().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            writer.shutdownNow();
        }

        assertThat(storedBalances()).containsExactly(entry(1, new BigDecimal("900.83")));
    }

    private UpdateAllBalancesService service(TimeDepositRepository deposits) {
        return new UpdateAllBalancesService(deposits, runs, transactionRunner, calculator, NOVEMBER, CHUNK_SIZE);
    }

    private void insertBasicDeposits(int count) {
        for (int id = 1; id <= count; id++) {
            insertDeposit(id, "basic", 31, "1000.00");
        }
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

    private Map<String, Object> storedRun() {
        return jdbcTemplate.queryForMap("SELECT status, last_processed_id FROM balance_update_runs");
    }

    private void awaitSessionWaitingForLock() {
        awaitSessionWaitingForLockOr(() -> false, "the second call never waited for a lock");
    }

    private void awaitWaitingForLockOrDone(Future<?> work) {
        awaitSessionWaitingForLockOr(work::isDone, "the other writer neither finished nor waited for a lock");
    }

    /**
     * Inside a transaction PostgreSQL caches statistics views until the transaction ends; clearing the snapshot
     * before each poll keeps session activity fresh also when called from within a chunk's transaction.
     */
    private void awaitSessionWaitingForLockOr(BooleanSupplier done, String failure) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            jdbcTemplate.execute("SELECT pg_stat_clear_snapshot()");
            Integer waiting = jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """, Integer.class);
            if (done.getAsBoolean() || waiting > 0) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError(failure);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for the other call");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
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

    /** Real repository that runs a hook after the first read, inside the chunk's transaction. */
    private static class AfterFirstRead implements TimeDepositRepository {

        private final TimeDepositRepository delegate;
        private final Runnable afterFirstRead;
        private boolean firstRead = true;

        AfterFirstRead(TimeDepositRepository delegate, Runnable afterFirstRead) {
            this.delegate = delegate;
            this.afterFirstRead = afterFirstRead;
        }

        @Override
        public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
            List<TimeDeposit> chunk = delegate.findChunkAfter(afterId, limit);
            if (firstRead) {
                firstRead = false;
                afterFirstRead.run();
            }
            return chunk;
        }

        @Override
        public void saveBalances(List<TimeDeposit> deposits) {
            delegate.saveBalances(deposits);
        }
    }

    /** Real repository shared by concurrent calls; counts saves per deposit and runs a hook after the first save. */
    private static class CountingSaves implements TimeDepositRepository {

        private final TimeDepositRepository delegate;
        private final Runnable afterFirstSave;
        private final AtomicBoolean firstSave = new AtomicBoolean(true);
        private final Map<Integer, Integer> saves = new ConcurrentHashMap<>();

        CountingSaves(TimeDepositRepository delegate, Runnable afterFirstSave) {
            this.delegate = delegate;
            this.afterFirstSave = afterFirstSave;
        }

        Map<Integer, Integer> savesPerDeposit() {
            return Map.copyOf(saves);
        }

        @Override
        public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
            return delegate.findChunkAfter(afterId, limit);
        }

        @Override
        public void saveBalances(List<TimeDeposit> deposits) {
            delegate.saveBalances(deposits);
            deposits.forEach(deposit -> saves.merge(deposit.getId(), 1, Integer::sum));
            if (firstSave.compareAndSet(true, false)) {
                afterFirstSave.run();
            }
        }
    }
}
