package org.ikigaidigital.interest;

/** Premium plan: 5% a year, interest starts after 45 days. */
public final class PremiumInterestPolicy implements InterestPolicy {

    private static final String PLAN_TYPE = "premium";
    private static final AnnualRate RATE = new AnnualRate(0.05);
    private static final int DAYS_BEFORE_INTEREST = 45;

    @Override
    public String planType() {
        return PLAN_TYPE;
    }

    @Override
    public double monthlyInterest(InterestContext deposit) {
        // Starting after 45 days also covers the 30-day interest-free period of every existing plan,
        // so InterestFreePeriod is not checked separately here.
        return deposit.days() > DAYS_BEFORE_INTEREST ? RATE.monthlyInterestOn(deposit.balance()) : 0.0;
    }
}
