package com.voltcanary.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.identity.config.RecoveryMailHealthConfiguration;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.mail.autoconfigure.MailHealthContributorAutoConfiguration;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class RecoveryMailHealthTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                MailSenderAutoConfiguration.class,
                MailHealthContributorAutoConfiguration.class
            )
        )
        .withUserConfiguration(RecoveryMailHealthConfiguration.class);

    @Test
    void blankSmtpHostDoesNotProbeDefaultLocalhostOrRegisterSecondMailContributor() {
        context.withPropertyValues("spring.mail.host=").run(application -> {
            assertThat(application).hasSingleBean(HealthIndicator.class);
            assertThat(application).doesNotHaveBean("mailHealthContributor");
            var health = application.getBean("mailHealthIndicator", HealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).containsEntry("configured", false);
        });
    }

    @Test
    void configuredSmtpOutageStillFailsHealth() throws Exception {
        var sender = mock(JavaMailSenderImpl.class);
        when(sender.getHost()).thenReturn("smtp.example.invalid");
        doThrow(new MessagingException("Fixture SMTP unavailable")).when(sender).testConnection();
        context
            .withBean("mailSender", JavaMailSenderImpl.class, () -> sender)
            .run(application -> {
                var health = application
                    .getBean("mailHealthIndicator", HealthIndicator.class)
                    .health();
                assertThat(health.getStatus()).isEqualTo(Status.DOWN);
            });
        verify(sender).testConnection();
    }

    @Test
    void blankSenderNeverConnectsAndConfiguredSenderCanRecover() throws Exception {
        var blank = mock(JavaMailSenderImpl.class);
        var configured = mock(JavaMailSenderImpl.class);
        when(blank.getHost()).thenReturn(" ");
        when(configured.getHost()).thenReturn("smtp.example.invalid");
        context
            .withBean("blankSender", JavaMailSenderImpl.class, () -> blank)
            .withBean("configuredSender", JavaMailSenderImpl.class, () -> configured)
            .run(application -> {
                var health = application
                    .getBean("mailHealthIndicator", HealthIndicator.class)
                    .health();
                assertThat(health.getStatus()).isEqualTo(Status.UP);
                assertThat(health.getDetails()).containsEntry("configured", true);
            });
        verify(blank, never()).testConnection();
        verify(configured).testConnection();
    }
}
