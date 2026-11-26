package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo data script would otherwise only be exercised on a manual local run. */
@SpringBootTest(classes = TimeDepositApplication.class)
@ActiveProfiles("local")
@Import(PostgresTestcontainersConfiguration.class)
class DemoDataTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void localProfileLoadsDemoData() {
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM time_deposits", Integer.class)).isEqualTo(8);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM withdrawals", Integer.class)).isEqualTo(3);
    }

    // The seed uses explicit ids; identity generation must continue after them. Rolled back, so the count holds.
    @Test
    @Transactional
    void insertsWithoutIdContinueAfterDemoData() {
        Integer depositId = jdbcTemplate.queryForObject(
                "INSERT INTO time_deposits (plan_type, days, balance) VALUES ('basic', 31, 1.00) RETURNING id",
                Integer.class);
        Integer withdrawalId = jdbcTemplate.queryForObject(
                "INSERT INTO withdrawals (time_deposit_id, amount, date) VALUES (1, 1.00, DATE '2026-01-01') RETURNING id",
                Integer.class);

        assertThat(depositId).isGreaterThan(8);
        assertThat(withdrawalId).isGreaterThan(3);
    }
}
