package org.ikigaidigital.bootstrap;

import org.ikigaidigital.application.port.in.GetTimeDepositsUseCase;
import org.ikigaidigital.application.port.out.TimeDepositQueries;
import org.ikigaidigital.application.service.GetTimeDepositsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free listing use case, which is not component-scanned. */
@Configuration(proxyBeanMethods = false)
class TimeDepositListingConfiguration {

    @Bean
    GetTimeDepositsUseCase getTimeDepositsUseCase(TimeDepositQueries queries,
                                                  @Value("${time-deposit.listing.default-page-size}") int defaultPageSize,
                                                  @Value("${time-deposit.listing.max-page-size}") int maxPageSize) {
        return new GetTimeDepositsService(queries, defaultPageSize, maxPageSize);
    }
}
