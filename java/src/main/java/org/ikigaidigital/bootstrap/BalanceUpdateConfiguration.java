package org.ikigaidigital.bootstrap;

import org.ikigaidigital.TimeDepositCalculator;
import org.ikigaidigital.application.port.in.UpdateAllBalancesUseCase;
import org.ikigaidigital.application.port.out.TimeDepositRepository;
import org.ikigaidigital.application.port.out.TransactionRunner;
import org.ikigaidigital.application.service.UpdateAllBalancesService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free domain and application classes, which are not component-scanned. */
@Configuration(proxyBeanMethods = false)
class BalanceUpdateConfiguration {

    /** The no-arg constructor registers the existing plans. */
    @Bean
    TimeDepositCalculator timeDepositCalculator() {
        return new TimeDepositCalculator();
    }

    @Bean
    UpdateAllBalancesUseCase updateAllBalancesUseCase(TimeDepositRepository deposits, TransactionRunner transactions,
                                                      TimeDepositCalculator calculator,
                                                      @Value("${time-deposit.balance-update.chunk-size}") int chunkSize) {
        return new UpdateAllBalancesService(deposits, transactions, calculator, chunkSize);
    }
}
