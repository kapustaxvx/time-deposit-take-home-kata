package org.ikigaidigital.application.port.out;

import org.ikigaidigital.application.TimeDepositView;

import java.util.List;

/** Read side used to list deposits with their withdrawals. */
public interface TimeDepositQueries {

    /**
     * Up to {@code limit} deposits with an id greater than {@code afterId}, ordered by id,
     * each with its withdrawals ordered by id. Ids start at 1, so {@code afterId = 0} reads from the beginning.
     */
    List<TimeDepositView> findPageAfter(int afterId, int limit);
}
