package org.ikigaidigital;

import org.ikigaidigital.interest.BasicInterestPolicy;
import org.ikigaidigital.interest.InterestContext;
import org.ikigaidigital.interest.InterestPolicy;
import org.ikigaidigital.interest.PremiumInterestPolicy;
import org.ikigaidigital.interest.StudentInterestPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public class TimeDepositCalculator {

    private static final int CENTS_SCALE = 2;
    private static final double NO_INTEREST = 0.0;

    private final Map<String, InterestPolicy> policiesByPlanType;

    /** Registration point for new plans. */
    public TimeDepositCalculator() {
        this(List.of(new BasicInterestPolicy(), new StudentInterestPolicy(), new PremiumInterestPolicy()));
    }

    /** Fails fast if two policies declare the same plan type. */
    public TimeDepositCalculator(Collection<? extends InterestPolicy> policies) {
        this.policiesByPlanType = policies.stream()
                .collect(Collectors.toUnmodifiableMap(InterestPolicy::planType, Function.identity()));
    }

    public void updateBalance(List<TimeDeposit> deposits) {
        for (TimeDeposit deposit : deposits) {
            double interest = monthlyInterest(deposit);
            deposit.setBalance(deposit.getBalance() + roundToCents(interest));
        }
    }

    private double monthlyInterest(TimeDeposit deposit) {
        // Unknown plan types earn no interest (original behaviour); the lookup is case-sensitive.
        InterestPolicy policy = policiesByPlanType.get(deposit.getPlanType());
        return policy == null ? NO_INTEREST : policy.monthlyInterest(toContext(deposit));
    }

    /** The only place that maps {@code TimeDeposit} to what policies see; a new criterion is added here. */
    private static InterestContext toContext(TimeDeposit deposit) {
        return new InterestContext(deposit.getBalance(), deposit.getDays());
    }

    /**
     * {@code new BigDecimal(double)} is intentional (not {@code BigDecimal.valueOf}): the exact binary value
     * is rounded, as in the original implementation, e.g. 0.015 is stored as 0.01499... and rounds to 0.01.
     */
    private static double roundToCents(double amount) {
        return new BigDecimal(amount).setScale(CENTS_SCALE, RoundingMode.HALF_UP).doubleValue();
    }
}
