package com.voltcanary.identity.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.mail.health.MailHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration(proxyBeanMethods = false)
public class RecoveryMailHealthConfiguration {

    @Bean("mailHealthIndicator")
    @ConditionalOnEnabledHealthIndicator("mail")
    HealthIndicator mailHealthIndicator(ObjectProvider<JavaMailSenderImpl> senders) {
        return () -> {
            boolean configured = false;
            for (var sender : senders.orderedStream().toList()) {
                if (sender.getHost() == null || sender.getHost().isBlank()) {
                    continue;
                }
                configured = true;
                Health health = new MailHealthIndicator(sender).health();
                if (!Status.UP.equals(health.getStatus())) {
                    return health;
                }
            }
            return Health.up().withDetail("configured", configured).build();
        };
    }
}
