package org.ikigaidigital.interest;

/**
 * No interest is applied for the first 30 days.
 * The requirement scopes this rule to the existing plans, so each policy opts in explicitly;
 * a future plan is free not to use it.
 */
public final class InterestFreePeriod {

    private static final int DAYS = 30;

    private InterestFreePeriod() {
    }

    public static boolean hasEnded(int days) {
        return days > DAYS;
    }
}
