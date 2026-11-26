package org.ikigaidigital.application.service;

import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.port.in.GetTimeDepositsUseCase;
import org.ikigaidigital.application.port.out.TimeDepositQueries;

import java.util.List;
import java.util.OptionalInt;

/**
 * Pages are read independently, without a transaction: while an interest run is in progress one page may
 * already include this month's interest and the next one not yet.
 */
public final class GetTimeDepositsService implements GetTimeDepositsUseCase {

    private final TimeDepositQueries queries;
    private final int defaultPageSize;
    private final int maxPageSize;

    public GetTimeDepositsService(TimeDepositQueries queries, int defaultPageSize, int maxPageSize) {
        if (maxPageSize < 1 || defaultPageSize < 1 || defaultPageSize > maxPageSize) {
            throw new IllegalArgumentException("page sizes must satisfy 1 <= default <= max, were default "
                    + defaultPageSize + " and max " + maxPageSize);
        }
        this.queries = queries;
        this.defaultPageSize = defaultPageSize;
        this.maxPageSize = maxPageSize;
    }

    /**
     * A limit above the maximum is rejected rather than capped: the response is a plain list and clients detect
     * the last page by its being shorter than requested, so a capped page would end their paging early.
     * {@code afterId} is not checked: a negative value simply reads from the beginning.
     */
    @Override
    public List<TimeDepositView> getTimeDeposits(int afterId, OptionalInt limit) {
        int pageSize = limit.orElse(defaultPageSize);
        if (pageSize < 1 || pageSize > maxPageSize) {
            throw new IllegalArgumentException("limit must be between 1 and " + maxPageSize + ", was " + pageSize);
        }
        return queries.findPageAfter(afterId, pageSize);
    }
}
