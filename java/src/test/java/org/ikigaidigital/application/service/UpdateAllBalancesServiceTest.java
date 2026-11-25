package org.ikigaidigital.application.service;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.entry;

// A broken cursor or stop condition loops forever; the timeout turns that into a failure.
@Timeout(5)
class UpdateAllBalancesServiceTest {

    private final InMemoryTimeDepositRepository repository = new InMemoryTimeDepositRepository();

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
        repository.add(new TimeDeposit(3, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(7, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(8, "unknown", 1000.00, 31));
        repository.add(new TimeDeposit(20, "basic", 1000.00, 31));
        repository.add(new TimeDeposit(21, "basic", 1000.00, 31));

        service(chunkSize).updateAllBalances();

        // Applied twice, a basic deposit would hold 1001.66.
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

    private UpdateAllBalancesService service(int chunkSize) {
        return new UpdateAllBalancesService(repository, new DirectTransactionRunner(), new TimeDepositCalculator(), chunkSize);
    }

    /** Hands out copies, so a balance changes only through {@link #saveBalances}, as in a database. */
    private static class InMemoryTimeDepositRepository implements TimeDepositRepository {

        private final TreeMap<Integer, TimeDeposit> deposits = new TreeMap<>();

        void add(TimeDeposit deposit) {
            deposits.put(deposit.getId(), deposit);
        }

        Map<Integer, Double> balances() {
            return deposits.values().stream()
                    .collect(Collectors.toMap(TimeDeposit::getId, TimeDeposit::getBalance, (a, b) -> a, TreeMap::new));
        }

        @Override
        public List<TimeDeposit> findChunkAfter(int afterId, int limit) {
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

    private static class DirectTransactionRunner implements TransactionRunner {

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return work.get();
        }
    }
}
