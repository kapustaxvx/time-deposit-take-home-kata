package org.ikigaidigital.application.port.in;

import org.ikigaidigital.application.TimeDepositView;

import java.util.List;
import java.util.OptionalInt;

/**
 * Lists time deposits with their withdrawals, one page at a time.
 * <p>
 * The README asks for all deposits; the response is paged instead so its size stays bounded on a large table.
 * Pages are keyset-based, so a deep page costs the same as the first one. To read everything, start with
 * {@code afterId = 0} and pass the id of the last returned deposit as the next {@code afterId}; a page shorter
 * than the requested size is the last one.
 */
public interface GetTimeDepositsUseCase {

    /**
     * Deposits with an id greater than {@code afterId}, ordered by id, each with its withdrawals ordered by id.
     *
     * @param limit page size; the configured default when empty
     * @throws IllegalArgumentException if {@code limit} is below 1 or above the configured maximum
     */
    List<TimeDepositView> getTimeDeposits(int afterId, OptionalInt limit);
}
