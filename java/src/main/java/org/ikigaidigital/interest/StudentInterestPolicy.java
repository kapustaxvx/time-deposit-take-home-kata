package org.ikigaidigital.interest;

/** Student plan: 3% a year after the interest-free period, no interest after one year. */
public final class StudentInterestPolicy implements InterestPolicy {

    private static final String PLAN_TYPE = "student";
    private static final AnnualRate RATE = new AnnualRate(0.03);
    /** One year is taken as 365 days, as in the original {@code days < 366}; leap years are not considered. */
    private static final int LAST_DAY_WITH_INTEREST = 365;

    @Override
    public String planType() {
        return PLAN_TYPE;
    }

    @Override
    public double monthlyInterest(InterestContext deposit) {
        return InterestFreePeriod.hasEnded(deposit.days()) && deposit.days() <= LAST_DAY_WITH_INTEREST
                ? RATE.monthlyInterestOn(deposit.balance())
                : 0.0;
    }
}
