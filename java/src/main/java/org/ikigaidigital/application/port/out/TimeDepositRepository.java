package org.ikigaidigital.application.port.out;

import org.ikigaidigital.TimeDeposit;

import java.util.List;

/** Storage used by interest accrual; deposits are processed in chunks ordered by id. */
public interface TimeDepositRepository {

    /**
     * Up to {@code limit} deposits with an id greater than {@code afterId}, ordered by id.
     * Ids start at 1, so {@code afterId = 0} reads from the beginning.
     */
    List<TimeDeposit> findChunkAfter(int afterId, int limit);

    /** Persists the balances of the given deposits; other columns are not touched. */
    void saveBalances(List<TimeDeposit> deposits);
}
