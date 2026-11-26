package org.ikigaidigital.application.port.out;

import org.ikigaidigital.TimeDeposit;

import java.util.List;

/** Storage used by interest accrual; deposits are processed in chunks ordered by id. */
public interface TimeDepositRepository {

    /**
     * Up to {@code limit} deposits with an id greater than {@code afterId}, ordered by id.
     * Ids start at 1, so {@code afterId = 0} reads from the beginning. The returned rows stay locked until the
     * surrounding transaction ends, so other writers cannot change them before {@link #saveBalances} writes
     * them back. Withdrawals are not read: they do not
     * affect interest (assumption; the requirements give them no role in the calculation).
     */
    List<TimeDeposit> findChunkAfter(int afterId, int limit);

    /**
     * Persists the balances of the given deposits; other columns are not touched. In particular {@code days} is not
     * advanced: deposits do not age through monthly runs, {@code days} is maintained by the record owner (assumption).
     */
    void saveBalances(List<TimeDeposit> deposits);
}
