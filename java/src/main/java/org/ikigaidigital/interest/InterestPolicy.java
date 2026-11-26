package org.ikigaidigital.interest;

/**
 * Interest rule of a single time deposit plan.
 * A new plan is added as a new implementation and registered with one line in the calculator's no-argument
 * constructor; the calculator's logic and the existing policies stay unchanged.
 */
public interface InterestPolicy {

    /** Plan type this policy applies to; matched case-sensitively against the deposit's plan type. */
    String planType();

    /** Unrounded interest for one month; rounding is applied once by the caller. */
    double monthlyInterest(InterestContext deposit);
}
