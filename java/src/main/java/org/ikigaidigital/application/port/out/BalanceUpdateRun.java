package org.ikigaidigital.application.port.out;

/**
 * State of the interest run for one period. {@code lastProcessedId} is the id of the last deposit whose
 * balance was updated; 0 means none yet (deposit ids start at 1).
 */
public record BalanceUpdateRun(int lastProcessedId, boolean completed) {
}
