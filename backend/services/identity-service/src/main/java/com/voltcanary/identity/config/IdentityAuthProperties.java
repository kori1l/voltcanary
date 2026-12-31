package com.voltcanary.identity.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@ConfigurationProperties(prefix = "app.auth")
@Getter
@Setter
@Validated
public class IdentityAuthProperties {

    private static final int MAX_EMAIL_ATTEMPTS = 1_000;
    private static final int MAX_IP_ATTEMPTS = 10_000;

    private long passwordResetTokenTtlSeconds = 900;
    private long emailVerificationTokenTtlSeconds = 86_400;
    private String mailEncryptionKey = "";
    private String mailFrom = "no-reply@voltcanary.local";

    @Valid
    private Login login = new Login();

    public static class Login {

        @Getter
        @Setter
        @Min(1)
        private int trackedKeyLimit = 20_000;

        @Getter
        @Setter
        @Min(1)
        @Max(MAX_EMAIL_ATTEMPTS)
        private int maxAttemptsPerEmail = 10;

        @Getter
        @Setter
        @Min(1)
        @Max(MAX_IP_ATTEMPTS)
        private int maxAttemptsPerIp = 50;

        @Getter
        @Setter
        @Min(1)
        private long attemptWindowSeconds = 60;

        @Getter
        @Setter
        @Min(1)
        private int failedAttemptsBeforeLockout = 5;

        @Getter
        @Setter
        @Min(1)
        private long lockoutSeconds = 300;
    }
}
