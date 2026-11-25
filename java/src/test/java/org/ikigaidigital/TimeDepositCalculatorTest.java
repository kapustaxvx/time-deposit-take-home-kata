package org.ikigaidigital;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Characterization tests: they pin the current behaviour of {@link TimeDepositCalculator#updateBalance}
 * before refactoring. Expected balances are compared exactly (no tolerance) because some cases differ
 * from a "naive" implementation by a single cent or a single double ulp.
 */
class TimeDepositCalculatorTest {

    private final TimeDepositCalculator calculator = new TimeDepositCalculator();

    @Nested
    class InterestRulesByPlanAndDays {

        @ParameterizedTest(name = "{0} plan at {1} days -> {2}")
        @CsvSource({
                "basic,   30,  1000.00",
                "student, 30,  1000.00",
                "premium, 30,  1000.00",
                "basic,   31,  1000.83",
                "basic,   366, 1000.83",
                "student, 31,  1002.50",
                "student, 365, 1002.50",
                "student, 366, 1000.00",
                "premium, 31,  1000.00",
                "premium, 45,  1000.00",
                "premium, 46,  1004.17",
                "premium, 366, 1004.17",
        })
        void appliesMonthlyInterestOnlyWithinThePlanDayRange(String planType, int days, double expectedBalance) {
            assertThat(balanceAfterUpdate(planType, 1000.00, days)).isEqualTo(expectedBalance);
        }
    }

    @Nested
    class InterestRounding {

        @ParameterizedTest(name = "{4}")
        @CsvSource({
                "basic,   0.59,   31, 0.59,              interest below half a cent rounds to zero",
                "basic,   18.00,  31, 18.01,             binary value of 0.015 is below the tie and rounds down",
                "premium, 18.00,  46, 18.07,             binary value of 0.075 is below the tie and rounds down",
                "premium, 3.60,   46, 3.62,              rate is applied before dividing by 12",
                "student, 10.00,  31, 10.02,             rate is applied before dividing by 12",
                "basic,   6.02,   31, 6.029999999999999, resulting balance is not rounded",
                "basic,   150.00, 31, 150.13,            exact tie 0.125 rounds half up",
        })
        void roundsOnlyTheInterestToCentsHalfUp(String planType, double balance, int days,
                                                double expectedBalance, String description) {
            assertThat(balanceAfterUpdate(planType, balance, days)).isEqualTo(expectedBalance);
        }
    }

    @Nested
    class PlanTypeMatching {

        @ParameterizedTest(name = "\"{0}\" earns no interest")
        @ValueSource(strings = {"Basic", "gold"})
        void unrecognisedPlanTypeEarnsNoInterest(String planType) {
            assertThat(balanceAfterUpdate(planType, 1000.00, 31)).isEqualTo(1000.00);
        }
    }

    @Nested
    class ListHandling {

        @Test
        void emptyListIsAccepted() {
            assertThatCode(() -> calculator.updateBalance(new ArrayList<>())).doesNotThrowAnyException();
        }

        @Test
        void eachDepositIsUpdatedIndependently() {
            TimeDeposit premium = new TimeDeposit(1, "premium", 1000.00, 46);
            TimeDeposit basicInFirstMonth = new TimeDeposit(2, "basic", 1000.00, 30);
            TimeDeposit student = new TimeDeposit(3, "student", 1000.00, 31);
            TimeDeposit basic = new TimeDeposit(4, "basic", 1234567.00, 45);

            calculator.updateBalance(List.of(premium, basicInFirstMonth, student, basic));

            assertThat(premium.getBalance()).isEqualTo(1004.17);
            assertThat(basicInFirstMonth.getBalance()).isEqualTo(1000.00);
            assertThat(student.getBalance()).isEqualTo(1002.50);
            assertThat(basic.getBalance()).isEqualTo(1235595.81);
        }
    }

    private double balanceAfterUpdate(String planType, double balance, int days) {
        TimeDeposit deposit = new TimeDeposit(1, planType, balance, days);
        calculator.updateBalance(List.of(deposit));
        return deposit.getBalance();
    }
}
