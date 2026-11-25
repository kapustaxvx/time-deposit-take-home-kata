package org.ikigaidigital.application.service;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.out.BalanceUpdateRun;
import org.ikigaidigital.application.port.out.BalanceUpdateRuns;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.entry;

// A broken cursor or stop condition loops forever; the timeout turns that into a failure.
@Timeout(5)
class UpdateAllBalancesServiceTest {

    // Two months of basic interest on 1000.00: 1000.83 + 0.83. The calculator does not round the balance itself,
    // so the double sum carries binary noise; the database stores 1001.66 (NUMERIC(19,2)).
    private static final double TWO_MONTHS = 1001.6600000000001;

    private final InMemoryTimeDepositRepository repository = new InMemoryTimeDepositRepository();
    private final InMemoryBalanceUpdateRuns runs = new InMemoryBalanceUpdateRuns();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-15T12:00:00Z"));

    @Test
    void emptyTableCompletesWithoutChanges() {
        service(3).updateAllBalances();

        assertThat(repository.balances()).isEmpty();
    }

    // 5 deposits: chunk 2 ends with a partial chunk, 5 fits exactly, 10 is larger than the table.
    // Ids have gaps, so a cursor that counts rows instead of following ids skips or repeats deposits.
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4, 5, 10})
    void appliesInterestToEveryDepositExactlyOnce(int chunkSize) {
        addFiveDeposits();

        service(chunkSize).updateAllBalances();

        // Applied twice, a basic deposit would hold TWO_MONTHS.
        assertThat(repository.balances()).containsExactly(
                entry(3, 1000.83),
                entry(7, 1000.83),
                entry(8, 1000.00),
                entry(20, 1000.83),
                entry(21, 1000.83));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsChunkSizeBelowOne(int chunkSize) {
        assertThatIllegalArgumentException().isThrownBy(() -> service(chunkSize));
    }

    @Test
    void secondCallInSameMonthChangesNothing() {
        addFiveDeposits();
        UpdateAllBalancesService service = service(2);

        service.updateAllBalances();
        clock.set("2026-11-28T08:00:00Z");
        service.updateAllBalances();

        assertThat(repository.balances()).containsEntry(3, 1000.83).containsEntry(21, 1000.83);
    }

    @Test
    void callInNextMonthAppliesInterestAgain() {
        addFiveDeposits();
        UpdateAllBalancesService service = service(2);

        service.updateAllBalances();
        clock.set("2026-12-15T12:00:00Z");
        service.updateAllBalances();

        assertThat(repository.balances()).containsEntry(3, TWO_MONTHS).containsEntry(21, TWO_MONTHS);
    }

    // Periods are calendar months in UTC: the last and first second of a month belong to different periods.
    @ParameterizedTest
    @CsvSource({
            "2026-11-30T23:59:59Z, 2026-12-01T00:00:00Z, 1001.6600000000001",
            "2026-11-01T00:00:00Z, 2026-11-30T23:59:59Z, 1000.83"
    })
    void periodIsCalendarMonthInUtc(String firstCall, String secondCall, double expectedBalance) {
        repository.add(new TimeDeposit(1, "basic", 1000.00, 31));
        UpdateAllBalancesService service = service(2);

        clock.set(firstCall);
        service.updateAllBalances();
        clock.set(secondCall);
        service.updateAllBalances();

        assertThat(repository.balances()).containsExactly(entry(1, expectedBalance));
    }

    @Test
    void callAfterFailureResumesAfterLastCompletedChunk() {
        addFiveDeposits();
        repository.failOnRead(2);
        UpdateAllBalancesService service = service(2);

        assertThatIllegalStateException().isThrownBy(service::updateAllBalances);
        service.updateAllBalances();

        assertThat(repository.balances()).containsExactly(
                entry(3, 1000.83),
                entry(7, 1000.83),
                entry(8, 1000.00),
                entry(20, 1000.83),
                entry(21, 1000.83));
    }

    private void addFiveDeposits() {
        repository.add(new TimeDeposit(3, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(7, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(8, "unknown", 1000.00, 31));
        repository.add(new TimeDeposit(20, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(21, "basic", 1000.00, 31));
    }

    private UpdateAllBalancesService service(int chunkSize) {
        return new UpdateAllBalancesService(repository, runs, new DirectTransactionRunner(), new TimeDepositCalculator(),
                clock, chunkSize);
    }

    /** Hands out copies, so a balance changes only through {@link #saveBalances}, as in a database. */
    private static class InMemoryTimeDepositRepository implements TimeDepositRepository {

        private final TreeMap<Integer, TimeDeposit> deposits = new TreeMap<>();
        private int failingRead;
        private int reads;

        void add(TimeDeposit deposit) {
            deposits.put(deposit.getId(), deposit);
        }

        /** The n-th read fails once, before anything of that chunk is written. */
        void failOnRead(int read) {
            failingRead = read;
        }

        Map<Integer, Double> balances() {
            return deposits.values().stream()
                    .collect(Collectors.toMap(TimeDeposit::getId, TimeDeposit::getBalance, (a, b) -> a, TreeMap::new));
        }

        @Override
        public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
            if (++reads == failingRead) {
                throw new IllegalStateException("simulated failure while reading chunk " + reads);
            }
            return deposits.tailMap(afterId, false).values().stream()
                    .limit(limit)
                    .map(d -> new TimeDeposit(d.getId(), d.getPlanType(), d.getBalance(), d.getDays()))
                    .toList();
        }

        @Override
        public void saveBalances(List<TimeDeposit> updated) {
            updated.forEach(d -> deposits.get(d.getId()).setBalance(d.getBalance()));
        }
    }

    private static class InMemoryBalanceUpdateRuns implements BalanceUpdateRuns {

        private final Map<LocalDate, BalanceUpdateRun> runs = new HashMap<>();

        @Override
        public void startIfAbsent(LocalDate period, Instant startedAt) {
            runs.putIfAbsent(period, new BalanceUpdateRun(0, false));
        }

        @Override
        public BalanceUpdateRun lockForUpdate(LocalDate period) {
            return runs.get(period);
        }

        @Override
        public void saveCheckpoint(LocalDate period, int lastProcessedId) {
            runs.put(period, new BalanceUpdateRun(lastProcessedId, runs.get(period).completed()));
        }

        @Override
        public void complete(LocalDate period, Instant finishedAt) {
            runs.put(period, new BalanceUpdateRun(runs.get(period).lastProcessedId(), true));
        }
    }

    private static class DirectTransactionRunner implements TransactionRunner {

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return work.get();
        }
    }

    private static class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(String instant) {
            now = Instant.parse(instant);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("the service is expected to use the clock's own zone");
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
