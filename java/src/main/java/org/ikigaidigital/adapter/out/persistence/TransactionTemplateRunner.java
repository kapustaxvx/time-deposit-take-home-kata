package org.ikigaidigital.adapter.out.persistence;

import org.ikigaidigital.application.port.out.TransactionRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Lives next to the JDBC adapter because the transaction belongs to the same {@code DataSource}: statements of
 * {@link JdbcTimeDepositRepository} issued inside {@code work} join it.
 */
@Component
class TransactionTemplateRunner implements TransactionRunner {

    private final TransactionTemplate transactionTemplate;

    TransactionTemplateRunner(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return transactionTemplate.execute(status -> work.get());
    }
}
