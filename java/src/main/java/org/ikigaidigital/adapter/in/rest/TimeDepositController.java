package org.ikigaidigital.adapter.in.rest;

import org.ikigaidigital.adapter.in.rest.api.TimeDepositsApi;
import org.ikigaidigital.adapter.in.rest.model.TimeDepositDto;
import org.ikigaidigital.application.port.in.GetTimeDepositsUseCase;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.OptionalInt;

/** The two endpoints of the contract in openapi.yaml; delegates to the inbound ports, holds no business logic. */
@RestController
class TimeDepositController implements TimeDepositsApi {

    private final GetTimeDepositsUseCase getTimeDeposits;
    private final UpdateAllBalancesUseCase updateAllBalances;

    TimeDepositController(GetTimeDepositsUseCase getTimeDeposits, UpdateAllBalancesUseCase updateAllBalances) {
        this.getTimeDeposits = getTimeDeposits;
        this.updateAllBalances = updateAllBalances;
    }

    @Override
    public ResponseEntity<List<TimeDepositDto>> getTimeDeposits(Integer afterId, Integer limit) {
        // afterId is never null: the generated parameter defaults to 0. Without limit the service applies its default.
        OptionalInt pageSize = limit == null ? OptionalInt.empty() : OptionalInt.of(limit);
        return ResponseEntity.ok(TimeDepositDtoMapper.toDtos(getTimeDeposits.getTimeDeposits(afterId, pageSize)));
    }

    @Override
    public ResponseEntity<Void> updateAllBalances() {
        // A repeated, overlapping or resumed run succeeds the same way, so there is a single response.
        updateAllBalances.updateAllBalances();
        return ResponseEntity.noContent().build();
    }

    /**
     * On these two request paths the only IllegalArgumentException is the service rejecting {@code limit}
     * (the other checks run once at startup). Scoped to this controller on purpose: an IllegalArgumentException
     * elsewhere stays a 500 instead of being reported as the client's fault. Other invalid input is not handled,
     * as the README allows.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail rejectInvalidLimit(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }
}
