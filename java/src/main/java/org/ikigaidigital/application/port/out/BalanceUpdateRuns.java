package org.ikigaidigital.application.port.out;

import java.time.Instant;
import java.time.LocalDate;

/** Tracks interest runs per period (first day of a calendar month). */
public interface BalanceUpdateRuns {

    /** Records a new, not yet started run for the period; an existing run for the period is left unchanged. */
    void startIfAbsent(LocalDate period, Instant startedAt);

    /**
     * Reads the run for the period and locks it until the surrounding transaction ends, so concurrent callers
     * process chunks one at a time and each sees the latest committed checkpoint. Must be called inside a
     * transaction, after {@link #startIfAbsent}.
     */
    BalanceUpdateRun lockForUpdate(LocalDate period);

    void saveCheckpoint(LocalDate period, int lastProcessedId);

    void complete(LocalDate period, Instant finishedAt);
}
