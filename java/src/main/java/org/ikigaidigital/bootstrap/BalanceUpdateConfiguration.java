package org.ikigaidigital.bootstrap;

import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.ikigaidigital.application.port.out.BalanceUpdateRuns;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.ikigaidigital.application.service.UpdateAllBalancesService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Wires the framework-free domain and application classes, which are not component-scanned. */
@Configuration(proxyBeanMethods = false)
class BalanceUpdateConfiguration {

    /** The no-arg constructor registers the existing plans. */
    @Bean
    TimeDepositCalculator timeDepositCalculator() {
        return new TimeDepositCalculator();
    }

    /** Interest periods are calendar months in UTC, independent of the server's time zone. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    UpdateAllBalancesUseCase updateAllBalancesUseCase(TimeDepositRepository deposits, BalanceUpdateRuns runs,
                                                      TransactionRunner transactions, TimeDepositCalculator calculator,
                                                      Clock clock,
                                                      @Value("${time-deposit.balance-update.chunk-size}") int chunkSize) {
        return new UpdateAllBalancesService(deposits, runs, transactions, calculator, clock, chunkSize);
    }
}
