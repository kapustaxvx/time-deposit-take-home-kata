package org.ikigaidigital.application.service;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;

import java.util.List;

/**
 * Walks the deposits in id order, one fixed-size chunk per transaction: read, calculate with
 * {@link TimeDepositCalculator#updateBalance}, save. Memory and lock time are bounded by the chunk size, and a
 * failure rolls back only the current chunk, never leaving it half-updated.
 * <p>
 * Rejected alternatives: {@code @Transactional} here (the application layer is framework-free) or on the
 * persistence adapter (cannot span read, calculation and write); a transactional decorator in bootstrap
 * (hidden boundary, self-invocation pitfalls); a single SQL {@code UPDATE ... CASE} (moves the interest rules
 * out of the domain and bypasses {@code updateBalance}).
 * <p>
 * Known gap until TEST-11: chunks committed before a failure are not recorded, so calling again applies interest
 * to them twice, and two overlapping runs can overwrite each other's balances.
 */
public final class UpdateAllBalancesService implements UpdateAllBalancesUseCase {

    // Deposit ids start at 1, so the cursor 0 reads from the beginning (TimeDepositRepository contract).
    private static final int BEFORE_FIRST_ID = 0;

    private final TimeDepositRepository deposits;
    private final TransactionRunner transactions;
    private final TimeDepositCalculator calculator;
    private final int chunkSize;

    public UpdateAllBalancesService(TimeDepositRepository deposits, TransactionRunner transactions,
                                    TimeDepositCalculator calculator, int chunkSize) {
        // LIMIT 0 would silently update nothing, a negative LIMIT fails in the database.
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize must be at least 1, was " + chunkSize);
        }
        this.deposits = deposits;
        this.transactions = transactions;
        this.calculator = calculator;
        this.chunkSize = chunkSize;
    }

    /**
     * Assumption: a deposit inserted while a run is in progress is included only if its id is above the cursor
     * at that moment. Generated ids grow, so new rows normally land ahead of the cursor and are included.
     */
    @Override
    public void updateAllBalances() {
        int afterId = BEFORE_FIRST_ID;
        while (true) {
            int cursor = afterId;
            List<TimeDeposit> chunk = transactions.inTransaction(() -> updateChunkAfter(cursor));
            // A partial chunk is the last one; this saves a final empty read unless the count is a multiple.
            if (chunk.size() < chunkSize) {
                return;
            }
            afterId = chunk.get(chunk.size() - 1).getId();
        }
    }

    private List<TimeDeposit> updateChunkAfter(int afterId) {
        List<TimeDeposit> chunk = deposits.findChunkAfter(afterId, chunkSize);
        calculator.updateBalance(chunk);
        deposits.saveBalances(chunk);
        return chunk;
    }
}
