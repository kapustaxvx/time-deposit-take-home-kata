package org.ikigaidigital.application.port.out;

import java.util.function.Supplier;

/**
 * Transaction boundary for use cases. A port rather than {@code @Transactional}, because the application layer
 * has no framework dependencies; the boundary stays visible in the use case code.
 */
public interface TransactionRunner {

    /** Runs {@code work} atomically: commits when it returns, rolls back and rethrows when it throws. */
    <T> T inTransaction(Supplier<T> work);
}
