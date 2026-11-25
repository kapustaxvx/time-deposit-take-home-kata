package org.ikigaidigital.adapter.out.persistence;

import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts JDBC round trips so tests can prove the absence of N+1 queries. */
@TestConfiguration(proxyBeanMethods = false)
class QueryCountingConfiguration {

    @Bean
    QueryCounter queryCounter() {
        return new QueryCounter();
    }

    @Bean
    static BeanPostProcessor countingDataSourceWrapper(QueryCounter queryCounter) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return bean instanceof DataSource dataSource
                        ? ProxyDataSourceBuilder.create(dataSource).listener(queryCounter).build()
                        : bean;
            }
        };
    }

    /** One executed statement or one executed batch counts as one query. */
    static class QueryCounter implements QueryExecutionListener {

        private final AtomicInteger count = new AtomicInteger();

        @Override
        public void beforeQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
        }

        @Override
        public void afterQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
            count.incrementAndGet();
        }

        void reset() {
            count.set(0);
        }

        int count() {
            return count.get();
        }
    }
}
