package org.ikigaidigital.application.port.in;

/** Applies one month of interest to every time deposit. */
public interface UpdateAllBalancesUseCase {

    /**
     * Applies interest at most once per calendar month (UTC). A repeated call in the same month, a call that
     * overlaps a running one and a call that resumes an interrupted run all return normally.
     */
    void updateAllBalances();
}
