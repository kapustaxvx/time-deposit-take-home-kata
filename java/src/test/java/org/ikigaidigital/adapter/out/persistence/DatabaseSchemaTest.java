package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.bootstrap.PostgresTestcontainersConfiguration;
import org.ikigaidigital.bootstrap.TimeDepositApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the Flyway schema against the README tables on a real PostgreSQL. */
@SpringBootTest(classes = TimeDepositApplication.class)
@Import(PostgresTestcontainersConfiguration.class)
class DatabaseSchemaTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void timeDepositsTableMatchesRequirements() {
        assertThat(columnsOf("time_deposits")).containsExactlyInAnyOrder(
                "id integer null:NO",
                "plan_type text null:NO",
                "days integer null:NO",
                "balance numeric(19,2) null:NO");
    }

    @Test
    void withdrawalsTableMatchesRequirements() {
        assertThat(columnsOf("withdrawals")).containsExactlyInAnyOrder(
                "id integer null:NO",
                "time_deposit_id integer null:NO",
                "amount numeric(19,2) null:NO",
                "date date null:NO");
    }

    @Test
    void balanceUpdateRunsTableTracksRunsPerPeriod() {
        assertThat(columnsOf("balance_update_runs")).containsExactlyInAnyOrder(
                "period date null:NO",
                "status text null:NO",
                "last_processed_id integer null:NO",
                "started_at timestamp with time zone null:NO",
                "finished_at timestamp with time zone null:YES");
    }

    @Test
    void withdrawalMustReferenceExistingDeposit() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO withdrawals (time_deposit_id, amount, date) VALUES (-1, 1.00, CURRENT_DATE)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void withdrawalsAreIndexedByDeposit() {
        List<String> indexDefinitions = jdbcTemplate.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE tablename = 'withdrawals'", String.class);

        assertThat(indexDefinitions).anyMatch(definition -> definition.endsWith("(time_deposit_id)"));
    }

    @Test
    void demoDataIsNotAppliedOutsideLocalProfile() {
        // Checked through Flyway history rather than row counts, which other integration tests may change.
        Integer seedRuns = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE script = 'R__demo_data.sql'", Integer.class);

        assertThat(seedRuns).isZero();
    }

    private List<String> columnsOf(String table) {
        return jdbcTemplate.query("""
                        SELECT column_name, data_type, numeric_precision, numeric_scale, is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = 'public' AND table_name = ?
                        """,
                (rs, rowNum) -> {
                    String type = rs.getString("data_type");
                    if (type.equals("numeric")) {
                        type += "(" + rs.getInt("numeric_precision") + "," + rs.getInt("numeric_scale") + ")";
                    }
                    return rs.getString("column_name") + " " + type + " null:" + rs.getString("is_nullable");
                },
                table);
    }
}
