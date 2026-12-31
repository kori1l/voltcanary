package com.voltcanary.simulator.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
public class SimulatorRuntimeConfiguration {

    @Bean
    Clock simulatorClock() {
        return Clock.systemUTC();
    }

    /** Every step of a run is durable by itself, whatever transaction the caller has. */
    @Bean
    TransactionTemplate simulationTransactions(PlatformTransactionManager transactionManager) {
        var transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactions;
    }
}
