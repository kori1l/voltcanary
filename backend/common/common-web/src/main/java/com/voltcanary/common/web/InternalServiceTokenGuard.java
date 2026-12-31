package com.voltcanary.common.web;

import java.util.Arrays;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/** Stops a service that would trust a missing or publicly known token outside local development. */
public final class InternalServiceTokenGuard implements EnvironmentPostProcessor, Ordered {

    private static final String LOCAL_PROFILE = "local";

    @Override
    public void postProcessEnvironment(
        ConfigurableEnvironment environment,
        SpringApplication application
    ) {
        if (Arrays.asList(environment.getActiveProfiles()).contains(LOCAL_PROFILE)) {
            return;
        }
        String token = environment.getProperty(InternalServiceToken.PROPERTY);
        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                InternalServiceToken.PROPERTY + " must be set outside the local profile"
            );
        }
        if (InternalServiceToken.isPublished(token)) {
            throw new IllegalStateException(
                InternalServiceToken.PROPERTY +
                    " has a value published in the repository; set a private one"
            );
        }
    }

    /** Runs after the configuration files and profiles are loaded. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
