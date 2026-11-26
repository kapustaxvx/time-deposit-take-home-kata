package org.ikigaidigital.adapter.in.rest;

import org.ikigaidigital.adapter.in.rest.model.TimeDepositDto;
import org.ikigaidigital.adapter.in.rest.model.WithdrawalDto;
import org.ikigaidigital.application.TimeDepositView;
import org.ikigaidigital.application.WithdrawalView;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TimeDepositDtoMapperTest {

    @Test
    void mapsEveryFieldKeepingWithdrawalOrderAndDecimalScale() {
        TimeDepositView view = new TimeDepositView(7, "premium", new BigDecimal("1000.00"), 46, List.of(
                new WithdrawalView(3, new BigDecimal("25.50"), LocalDate.parse("2026-03-10")),
                new WithdrawalView(2, new BigDecimal("50.00"), LocalDate.parse("2026-02-01"))));

        TimeDepositDto dto = TimeDepositDtoMapper.toDtos(List.of(view)).get(0);

        assertThat(dto.getId()).isEqualTo(7);
        assertThat(dto.getPlanType()).isEqualTo("premium");
        // Same scale as stored, so the JSON shows 1000.00 rather than 1000.0.
        assertThat(dto.getBalance()).isEqualTo(new BigDecimal("1000.00"));
        assertThat(dto.getDays()).isEqualTo(46);
        assertThat(dto.getWithdrawals()).containsExactly(
                new WithdrawalDto(3, new BigDecimal("25.50"), LocalDate.parse("2026-03-10")),
                new WithdrawalDto(2, new BigDecimal("50.00"), LocalDate.parse("2026-02-01")));
    }

    @Test
    void depositWithoutWithdrawalsGetsAnEmptyList() {
        TimeDepositView view = new TimeDepositView(1, "basic", new BigDecimal("1000.00"), 31, List.of());

        assertThat(TimeDepositDtoMapper.toDto(view).getWithdrawals()).isNotNull().isEmpty();
    }
}
