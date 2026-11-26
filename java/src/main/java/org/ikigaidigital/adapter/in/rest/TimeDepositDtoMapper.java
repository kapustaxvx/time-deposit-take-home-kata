package org.ikigaidigital.adapter.in.rest;

import org.ikigaidigital.adapter.in.rest.model.TimeDepositDto;
import org.ikigaidigital.adapter.in.rest.model.WithdrawalDto;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;

import java.util.List;

/** Maps the application read model to the generated API DTOs. Amounts stay exact decimals, never double. */
final class TimeDepositDtoMapper {

    private TimeDepositDtoMapper() {
    }

    static List<TimeDepositDto> toDtos(List<TimeDepositView> deposits) {
        return deposits.stream().map(TimeDepositDtoMapper::toDto).toList();
    }

    static TimeDepositDto toDto(TimeDepositView deposit) {
        return new TimeDepositDto(deposit.id(), deposit.planType(), deposit.balance(), deposit.days(),
                deposit.withdrawals().stream().map(TimeDepositDtoMapper::toDto).toList());
    }

    static WithdrawalDto toDto(WithdrawalView withdrawal) {
        return new WithdrawalDto(withdrawal.id(), withdrawal.amount(), withdrawal.date());
    }
}
