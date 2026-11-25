package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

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
}
