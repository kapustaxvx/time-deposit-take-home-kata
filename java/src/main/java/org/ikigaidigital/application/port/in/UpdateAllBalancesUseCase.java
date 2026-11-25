package org.ikigaidigital.application.port.in;

/** Applies one month of interest to every time deposit. */
public interface UpdateAllBalancesUseCase {

    /**
     * Not idempotent yet: every call applies interest again. Protection against repeated, overlapping and
     * interrupted runs comes with run tracking (TEST-11); until then this use case is not exposed via REST.
     */
    void updateAllBalances();
}
