package org.ikigaidigital.application.service;

import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.ikigaidigital.application.port.out.TimeDepositQueries;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class GetTimeDepositsServiceTest {

    private static final int DEFAULT_PAGE_SIZE = 2;
    private static final int MAX_PAGE_SIZE = 3;

    private final InMemoryTimeDepositQueries queries = new InMemoryTimeDepositQueries();
    private final GetTimeDepositsService service;

    GetTimeDepositsServiceTest() {
        // Ids with gaps, so a cursor that counts rows instead of following ids is caught.
        for (int id : new int[]{2, 4, 6, 8, 10}) {
            queries.add(deposit(id, id == 4
                    ? List.of(withdrawal(41, "10.00"), withdrawal(42, "20.00"))
                    : List.of()));
        }
        service = new GetTimeDepositsService(queries, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE);
    }

    @Test
    void usesDefaultPageSizeWithoutLimit() {
        assertThat(idsOf(service.getTimeDeposits(0, OptionalInt.empty()))).containsExactly(2, 4);
    }

    @ParameterizedTest
    @CsvSource({
            "1, 2",
            "3, 2;4;6" // the maximum itself is allowed
    })
    void returnsRequestedNumberOfDeposits(int limit, String expectedIds) {
        assertThat(idsOf(service.getTimeDeposits(0, OptionalInt.of(limit))))
                .containsExactlyElementsOf(parseIds(expectedIds));
    }

    // Rejected rather than capped: with a plain list, a capped page would look like the end of the data.
    @ParameterizedTest
    @ValueSource(ints = {0, -1, MAX_PAGE_SIZE + 1})
    void rejectsLimitOutsideAllowedRange(int limit) {
        assertThatIllegalArgumentException().isThrownBy(() -> service.getTimeDeposits(0, OptionalInt.of(limit)));
    }

    @Test
    void returnsDepositsAfterGivenId() {
        assertThat(idsOf(service.getTimeDeposits(4, OptionalInt.of(3)))).containsExactly(6, 8, 10);
        assertThat(service.getTimeDeposits(10, OptionalInt.of(3))).isEmpty();
    }

    @Test
    void pagingThroughAllDepositsReturnsEachOnceInOrder() {
        List<TimeDepositView> all = new ArrayList<>();
        int afterId = 0;
        List<TimeDepositView> page;
        int pages = 0;
        do {
            // A cursor that does not advance would page forever; 5 deposits in pages of 2 take 3 pages.
            assertThat(++pages).as("pages read").isLessThanOrEqualTo(3);
            page = service.getTimeDeposits(afterId, OptionalInt.of(2));
            all.addAll(page);
            if (!page.isEmpty()) {
                afterId = page.get(page.size() - 1).id();
            }
        } while (page.size() == 2);

        assertThat(idsOf(all)).containsExactly(2, 4, 6, 8, 10);
        assertThat(all.get(1).withdrawals()).extracting(WithdrawalView::id).containsExactly(41, 42);
    }

    @ParameterizedTest
    @CsvSource({
            "0, 3", // default below 1
            "4, 3", // default above maximum
            "1, 0"  // maximum below 1
    })
    void rejectsInvalidPageSizeConfiguration(int defaultPageSize, int maxPageSize) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new GetTimeDepositsService(queries, defaultPageSize, maxPageSize));
    }

    private static List<Integer> idsOf(List<TimeDepositView> deposits) {
        return deposits.stream().map(TimeDepositView::id).toList();
    }

    private static List<Integer> parseIds(String ids) {
        return Arrays.stream(ids.split(";")).map(Integer::valueOf).toList();
    }

    private static TimeDepositView deposit(int id, List<WithdrawalView> withdrawals) {
        return new TimeDepositView(id, "basic", new BigDecimal("1000.00"), 31, withdrawals);
    }

    private static WithdrawalView withdrawal(int id, String amount) {
        return new WithdrawalView(id, new BigDecimal(amount), LocalDate.parse("2026-01-15"));
    }

    private static class InMemoryTimeDepositQueries implements TimeDepositQueries {

        private final TreeMap<Integer, TimeDepositView> deposits = new TreeMap<>();

        void add(TimeDepositView deposit) {
            deposits.put(deposit.id(), deposit);
        }

        @Override
        public List<TimeDepositView> findPageAfter(int afterId, int limit) {
            return deposits.tailMap(afterId, false).values().stream().limit(limit).toList();
        }
    }
}
