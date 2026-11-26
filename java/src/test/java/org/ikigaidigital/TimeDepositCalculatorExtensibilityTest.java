package org.ikigaidigital;

import org.ikigaidigital.interest.AnnualRate;
import org.ikigaidigital.interest.InterestContext;
import org.ikigaidigital.interest.InterestPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A new plan is added by implementing {@link InterestPolicy} and registering it; here it is registered through
 * the constructor taking policies, in production with one line in the no-argument one. Neither changes the
 * calculator's logic or the existing policies.
 */
class TimeDepositCalculatorExtensibilityTest {

    /** A plan that does not exist in production: 7% a year from the first day, no interest-free period. */
    private record LoyaltyInterestPolicy(String planType, AnnualRate rate) implements InterestPolicy {

        @Override
        public double monthlyInterest(InterestContext deposit) {
            return rate.monthlyInterestOn(deposit.balance());
        }
    }

    private static final InterestPolicy LOYALTY = new LoyaltyInterestPolicy("loyalty", new AnnualRate(0.07));

    private final TimeDepositCalculator calculator = new TimeDepositCalculator(List.of(LOYALTY));

    @Test
    void appliesARegisteredNewPlan() {
        // 1000.00 * 0.07 / 12 = 5.8333... -> rounded to 5.83 by the calculator
        assertThat(balanceAfterUpdate(calculator, "loyalty", 100)).isEqualTo(1005.83);
    }

    @Test
    void doesNotImposeTheInterestFreePeriodOnNewPlans() {
        assertThat(balanceAfterUpdate(calculator, "loyalty", 10)).isEqualTo(1005.83);
    }

    @Test
    void onlyRegisteredPlansEarnInterest() {
        assertThat(balanceAfterUpdate(calculator, "basic", 100)).isEqualTo(1000.00);
    }

    @Test
    void rejectsTwoPoliciesForTheSamePlanType() {
        InterestPolicy anotherLoyalty = new LoyaltyInterestPolicy("loyalty", new AnnualRate(0.01));

        assertThatThrownBy(() -> new TimeDepositCalculator(List.of(LOYALTY, anotherLoyalty)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static double balanceAfterUpdate(TimeDepositCalculator calculator, String planType, int days) {
        TimeDeposit deposit = new TimeDeposit(1, planType, 1000.00, days);
        calculator.updateBalance(List.of(deposit));
        return deposit.getBalance();
    }
}
