package org.ikigaidigital.interest;

/** Basic plan: 1% a year after the interest-free period, no upper limit. */
public final class BasicInterestPolicy implements InterestPolicy {

    private static final String PLAN_TYPE = "basic";
    private static final AnnualRate RATE = new AnnualRate(0.01);

    @Override
    public String planType() {
        return PLAN_TYPE;
    }

    @Override
    public double monthlyInterest(InterestContext deposit) {
        return InterestFreePeriod.hasEnded(deposit.days()) ? RATE.monthlyInterestOn(deposit.balance()) : 0.0;
    }
}
