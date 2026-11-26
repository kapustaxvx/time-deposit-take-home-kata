package org.ikigaidigital.interest;

/**
 * The deposit data an interest rule may use, copied from {@code TimeDeposit} by the calculator.
 * A new criterion (a new field of {@code TimeDeposit}) is added here and in the calculator's mapping only;
 * existing policies ignore what they do not need and stay unchanged.
 * A separate type rather than {@code TimeDeposit} itself keeps this package independent of the shared class.
 *
 * @param balance current balance, before this month's interest
 * @param days    age of the deposit in days
 */
public record InterestContext(double balance, int days) {
}
