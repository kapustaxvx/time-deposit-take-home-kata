package org.ikigaidigital.interest;

/** Annual interest rate of a plan, e.g. {@code 0.03} for 3%. */
public record AnnualRate(double value) {

    private static final int MONTHS_PER_YEAR = 12;

    /**
     * The order {@code (balance * rate) / 12} is intentional and matches the original calculation.
     * A precomputed monthly rate ({@code rate / 12}) gives a different double and can change
     * the rounded interest by a cent (e.g. premium, balance 3.60).
     */
    public double monthlyInterestOn(double balance) {
        return balance * value / MONTHS_PER_YEAR;
    }
}
