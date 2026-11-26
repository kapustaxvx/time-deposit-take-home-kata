package org.ikigaidigital.adapter.in.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Both endpoints over real HTTP against PostgreSQL. */
@SpringBootTest(classes = TimeDepositApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestcontainersConfiguration.class)
class TimeDepositApiIntegrationTest {

    private static final String DEPOSITS = "/time-deposits";
    private static final String BALANCE_UPDATES = "/time-deposits/balance-updates";

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.execute("TRUNCATE withdrawals, time_deposits, balance_update_runs");
    }

    @Test
    void listReturnsTheContractSchemaWithExactFieldNamesAndAmounts() {
        insertDeposit(1, "basic", 31, "1000.00");
        insertDeposit(2, "premium", 46, "2500.50");
        insertWithdrawal(11, 2, "25.50", "2026-02-01");
        insertWithdrawal(10, 2, "100.00", "2026-01-15");

        ResponseEntity<String> response = http.getForEntity(DEPOSITS, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        // Compared as text: field names and order, the scale of amounts and the date format are all part of it.
        assertThat(response.getBody()).isEqualTo("["
                + "{\"id\":1,\"planType\":\"basic\",\"balance\":1000.00,\"days\":31,\"withdrawals\":[]},"
                + "{\"id\":2,\"planType\":\"premium\",\"balance\":2500.50,\"days\":46,\"withdrawals\":["
                + "{\"id\":10,\"amount\":100.00,\"date\":\"2026-01-15\"},"
                + "{\"id\":11,\"amount\":25.50,\"date\":\"2026-02-01\"}]}"
                + "]");
    }

    @Test
    void listContinuesAfterTheGivenIdWithTheGivenPageSize() {
        insertDeposit(1, "basic", 31, "1000.00");
        insertDeposit(2, "basic", 31, "1000.00");
        insertDeposit(3, "basic", 31, "1000.00");

        ResponseEntity<String> response = http.getForEntity(DEPOSITS + "?afterId=1&limit=1", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).startsWith("[{\"id\":2,").doesNotContain("\"id\":3");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1001})
    void listRejectsLimitOutsideAllowedRangeAsProblemDetail(int limit) {
        ResponseEntity<String> response = http.getForEntity(DEPOSITS + "?limit=" + limit, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("\"status\":400").contains("limit must be between 1 and 1000");
    }

    @Test
    void listWithoutLimitReturnsTheConfiguredDefaultPageSize() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO time_deposits (id, plan_type, days, balance)
                SELECT g, 'basic', 31, 1000.00 FROM generate_series(1, 101) g
                """);

        JsonNode page = new ObjectMapper().readTree(http.getForEntity(DEPOSITS, String.class).getBody());

        // time-deposit.listing.default-page-size in application.yml
        assertThat(page).hasSize(100);
        assertThat(page.get(99).get("id").asInt()).isEqualTo(100);
    }

    @Test
    void listAcceptsTheMaximumLimit() {
        insertDeposit(1, "basic", 31, "1000.00");

        assertThat(http.getForEntity(DEPOSITS + "?limit=1000", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void updateAppliesOneMonthOfInterestPerPlanAndLeavesDaysAlone() {
        insertPlanBoundaries();

        ResponseEntity<Void> response = http.postForEntity(BALANCE_UPDATES, null, Void.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(response.getBody()).isNull();
        assertThat(balances()).containsExactlyEntriesOf(expectedAfterOneMonth());
        assertThat(jdbcTemplate.queryForList("SELECT days FROM time_deposits ORDER BY id", Integer.class))
                .containsExactly(30, 31, 365, 366, 45, 46, 45, 100);
    }

    @Test
    void repeatedUpdateInTheSameMonthSucceedsWithoutChangingBalances() {
        insertPlanBoundaries();
        http.postForEntity(BALANCE_UPDATES, null, Void.class);

        ResponseEntity<Void> repeated = http.postForEntity(BALANCE_UPDATES, null, Void.class);

        assertThat(repeated.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(balances()).containsExactlyEntriesOf(expectedAfterOneMonth());
    }

    @Test
    void applicationExposesExactlyTheTwoContractEndpoints() {
        // Only handlers of this application count: Swagger UI and Spring's /error are documentation and framework.
        Set<String> endpoints = new HashSet<>();
        handlerMapping.getHandlerMethods().forEach((RequestMappingInfo info, HandlerMethod method) -> {
            if (method.getBeanType().getPackageName().startsWith("org.ikigaidigital")) {
                info.getMethodsCondition().getMethods()
                        .forEach(verb -> info.getPatternValues().forEach(path -> endpoints.add(verb + " " + path)));
            }
        });

        assertThat(endpoints).containsExactlyInAnyOrder("GET " + DEPOSITS, "POST " + BALANCE_UPDATES);
    }

    /** The same boundaries as the local demo data: the first and last day each plan earns interest. */
    private void insertPlanBoundaries() {
        insertDeposit(1, "basic", 30, "1000.00");
        insertDeposit(2, "basic", 31, "1000.00");
        insertDeposit(3, "student", 365, "1000.00");
        insertDeposit(4, "student", 366, "1000.00");
        insertDeposit(5, "premium", 45, "1000.00");
        insertDeposit(6, "premium", 46, "1000.00");
        insertDeposit(7, "basic", 45, "1234567.00");
        insertDeposit(8, "gold", 100, "500.00"); // unknown plan type: no interest
    }

    private static Map<Integer, BigDecimal> expectedAfterOneMonth() {
        Map<Integer, BigDecimal> expected = new LinkedHashMap<>();
        expected.put(1, new BigDecimal("1000.00"));    // basic, still in the first 30 days
        expected.put(2, new BigDecimal("1000.83"));    // basic 1%: 0.8333 -> 0.83
        expected.put(3, new BigDecimal("1002.50"));    // student 3%
        expected.put(4, new BigDecimal("1000.00"));    // student after one year
        expected.put(5, new BigDecimal("1000.00"));    // premium before day 46
        expected.put(6, new BigDecimal("1004.17"));    // premium 5%: 4.1666 -> 4.17
        expected.put(7, new BigDecimal("1235595.81")); // basic 1%: 1028.8058 -> 1028.81
        expected.put(8, new BigDecimal("500.00"));
        return expected;
    }

    private Map<Integer, BigDecimal> balances() {
        Map<Integer, BigDecimal> balances = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT id, balance FROM time_deposits ORDER BY id",
                row -> {
                    balances.put(row.getInt("id"), row.getBigDecimal("balance"));
                });
        return balances;
    }

    private void insertDeposit(int id, String planType, int days, String balance) {
        jdbcTemplate.update("INSERT INTO time_deposits (id, plan_type, days, balance) VALUES (?, ?, ?, ?)",
                id, planType, days, new BigDecimal(balance));
    }

    private void insertWithdrawal(int id, int depositId, String amount, String date) {
        jdbcTemplate.update("INSERT INTO withdrawals (id, time_deposit_id, amount, date) VALUES (?, ?, ?, ?::date)",
                id, depositId, new BigDecimal(amount), date);
    }
}
