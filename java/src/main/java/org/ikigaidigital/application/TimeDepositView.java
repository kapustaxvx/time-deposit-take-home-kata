package org.ikigaidigital.application;

import java.math.BigDecimal;
import java.util.List;

/**
 * Read model for listing deposits with their withdrawals. Separate from the shared {@code TimeDeposit},
 * which has no withdrawals and must not change; amounts are exact decimals from storage.
 */
public record TimeDepositView(int id, String planType, BigDecimal balance, int days, List<WithdrawalView> withdrawals) {

    public TimeDepositView {
        withdrawals = List.copyOf(withdrawals);
    }
}
