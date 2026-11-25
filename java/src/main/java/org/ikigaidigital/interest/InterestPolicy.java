package org.ikigaidigital.interest;

/**
 * Interest rule of a single time deposit plan.
 * A new plan is added as a new implementation and registered in the calculator;
 * existing policies and the calculator stay unchanged.
 */
public interface InterestPolicy {

    /** Plan type this policy applies to; matched case-sensitively against the deposit's plan type. */
    String planType();

    /** Unrounded interest for one month; rounding is applied once by the caller. */
    double monthlyInterest(double balance, int days);
}
