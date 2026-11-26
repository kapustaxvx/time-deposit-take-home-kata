package org.ikigaidigital.application.service;

import org.ikigaidigital.TimeDeposit;
import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.ikigaidigital.application.port.out.BalanceUpdateRun;
import org.ikigaidigital.application.port.out.BalanceUpdateRuns;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Applies one month of interest at most once per period (calendar month in the clock's zone, UTC by design).
 * Deposits are walked in id order, one fixed-size chunk per transaction: lock the period's run, read the chunk
 * after the run's checkpoint, calculate with {@link TimeDepositCalculator#updateBalance}, save balances and the
 * new checkpoint. Memory and lock time are bounded by the chunk size.
 * <ul>
 *   <li>A failure rolls back the current chunk together with its checkpoint; the next call resumes after the
 *       last committed chunk.</li>
 *   <li>Concurrent calls wait on the period's row lock and take turns chunk by chunk, each continuing from the
 *       latest committed checkpoint, so every chunk is processed once and all calls return normally.</li>
 *   <li>Locks are always taken in the same order (period row, then deposit rows), so runs cannot deadlock.</li>
 * </ul>
 * Assumptions: an earlier period left unfinished is not caught up, each call works on the current month only;
 * a deposit created after the period's run completed earns interest from the next period.
 * <p>
 * Rejected alternatives: {@code @Transactional} here (the application layer is framework-free) or on the
 * persistence adapter (cannot span read, calculation and write); a transactional decorator in bootstrap
 * (hidden boundary, self-invocation pitfalls); a single SQL {@code UPDATE ... CASE} (moves the interest rules
 * out of the domain and bypasses {@code updateBalance}); a session advisory lock for the whole run (it belongs to
 * one connection while chunks run on any pooled connection, so it would need a dedicated connection).
 */
public final class UpdateAllBalancesService implements UpdateAllBalancesUseCase {

    // System.Logger keeps this layer free of logging libraries; Spring Boot routes it to the application's log.
    private static final Logger LOG = System.getLogger(UpdateAllBalancesService.class.getName());

    private final TimeDepositRepository deposits;
    private final BalanceUpdateRuns runs;
    private final TransactionRunner transactions;
    private final TimeDepositCalculator calculator;
    private final Clock clock;
    private final int chunkSize;

    public UpdateAllBalancesService(TimeDepositRepository deposits, BalanceUpdateRuns runs,
                                    TransactionRunner transactions, TimeDepositCalculator calculator,
                                    Clock clock, int chunkSize) {
        // LIMIT 0 would silently update nothing, a negative LIMIT fails in the database.
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize must be at least 1, was " + chunkSize);
        }
        this.deposits = deposits;
        this.runs = runs;
        this.transactions = transactions;
        this.calculator = calculator;
        this.clock = clock;
        this.chunkSize = chunkSize;
    }

    /**
     * Assumption: a deposit inserted while a run is in progress is included only if its id is above the
     * checkpoint at that moment. Generated ids grow, so new rows normally land ahead of it and are included.
     */
    @Override
    public void updateAllBalances() {
        LocalDate period = YearMonth.now(clock).atDay(1);
        String logPrefix = "Interest run for " + YearMonth.from(period) + ": ";
        long startedAt = System.nanoTime();
        transactions.inTransaction(() -> {
            runs.startIfAbsent(period, clock.instant());
            return null;
        });
        int processed = 0;
        try {
            ChunkOutcome chunk = transactions.inTransaction(() -> processNextChunk(period));
            if (chunk.runWasComplete()) {
                LOG.log(Level.INFO, () -> logPrefix + "already complete, nothing to do");
                return;
            }
            // Logged after the first chunk: only then is it known whether there was anything to do.
            int startedAfterId = chunk.afterId();
            LOG.log(Level.INFO, () -> logPrefix + (startedAfterId == 0 ? "starting" : "continuing after deposit id " + startedAfterId));
            processed += chunk.processed();
            // A concurrent call may complete the run; the chunks it took are not counted here.
            while (!chunk.runComplete()) {
                chunk = transactions.inTransaction(() -> processNextChunk(period));
                processed += chunk.processed();
            }
        } catch (RuntimeException e) {
            // The cause's stack trace is logged once, by whoever handles the exception; this adds where it stopped.
            int processedBeforeFailure = processed;
            LOG.log(Level.WARNING, () -> logPrefix + "stopped after " + processedBeforeFailure + " deposits processed by this call;"
                    + " the next call resumes from the last committed chunk: " + e);
            throw e;
        }
        int processedTotal = processed;
        long millis = (System.nanoTime() - startedAt) / 1_000_000;
        LOG.log(Level.INFO, () -> logPrefix + "complete, " + processedTotal + " deposits processed by this call in " + millis + " ms");
    }

    private ChunkOutcome processNextChunk(LocalDate period) {
        // The checkpoint is read under the lock in every chunk, never cached: a concurrent call may have moved it.
        BalanceUpdateRun run = runs.lockForUpdate(period);
        if (run.completed()) {
            return new ChunkOutcome(run.lastProcessedId(), 0, true, true);
        }
        List<TimeDeposit> chunk = deposits.findChunkAfter(run.lastProcessedId(), chunkSize);
        calculator.updateBalance(chunk);
        deposits.saveBalances(chunk);
        if (!chunk.isEmpty()) {
            runs.saveCheckpoint(period, chunk.get(chunk.size() - 1).getId());
        }
        // A partial chunk is the last one; this saves a final empty read unless the count is a multiple.
        boolean last = chunk.size() < chunkSize;
        if (last) {
            runs.complete(period, clock.instant());
        }
        LOG.log(Level.DEBUG, () -> "Interest run for " + YearMonth.from(period) + ": " + chunk.size()
                + " deposits processed after id " + run.lastProcessedId());
        return new ChunkOutcome(run.lastProcessedId(), chunk.size(), false, last);
    }

    /**
     * @param afterId         checkpoint the chunk started from
     * @param processed       deposits processed in this chunk
     * @param runWasComplete  the run was already complete, nothing was read
     * @param runComplete     the run is complete after this chunk
     */
    private record ChunkOutcome(int afterId, int processed, boolean runWasComplete, boolean runComplete) {
    }
}
