package com.voltcanary.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.voltcanary.common.events.identity.UserStatus;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.PlatformLanguage;
import com.voltcanary.identity.domain.RecoveryPurpose;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.dto.ForgotPasswordRequest;
import com.voltcanary.identity.i18n.IdentityMessages;
import com.voltcanary.identity.repository.UserRepository;
import com.voltcanary.identity.service.AuthService;
import com.voltcanary.identity.service.RecoveryMail;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:recovery-delivery-boundary-test;DB_CLOSE_DELAY=-1",
        "spring.jpa.open-in-view=false",
        "app.auth.mail-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    }
)
class RecoveryDeliveryBoundaryTest {

    private static final int DELIVERY_TIMEOUT_MILLIS = 10_000;

    @Autowired
    private AuthService auth;

    @Autowired
    private RecoveryMail mail;

    @Autowired
    private UserRepository users;

    @Autowired
    private TransactionTemplate transactions;

    @MockitoBean
    private JavaMailSender sender;

    @Test
    void resetCodeGoesOnlyToTheAccountMailbox() {
        String email = registeredEmail();
        var response = auth.forgotPassword(new ForgotPasswordRequest(email));
        var delivered = delivered();
        assertThat(response.message()).isEqualTo("password reset requested");
        assertThat(delivered.getTo()).containsExactly(email);
        assertThat(delivered.getText()).contains("password reset code");
    }

    @ParameterizedTest
    @EnumSource(PlatformLanguage.class)
    void resetMailUsesTheLanguageOfTheRequest(PlatformLanguage language) {
        String email = registeredEmail();
        LocaleContextHolder.setLocale(Locale.forLanguageTag(language.code()));
        try {
            auth.forgotPassword(new ForgotPasswordRequest(email));
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
        assertThat(delivered().getSubject()).isEqualTo(
            IdentityMessages.MAIL_PASSWORD_RESET_SUBJECT.text(language)
        );
    }

    private String registeredEmail() {
        String email = "recovery-" + UUID.randomUUID() + "@example.test";
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail(email);
        user.setPasswordHash("unused-in-this-test");
        user.setRole(UserRole.USER);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        users.save(user);
        return email;
    }

    private SimpleMailMessage delivered() {
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender, timeout(DELIVERY_TIMEOUT_MILLIS)).send(message.capture());
        return message.getValue();
    }

    @Test
    void rolledBackResetDoesNotSendAMessage() {
        transactions.executeWithoutResult(status -> {
            mail.queue("ignored@example.test", RecoveryPurpose.PASSWORD_RESET, "uncommitted-code");
            status.setRollbackOnly();
        });
        verifyNoInteractions(sender);
    }

    @Test
    void recoveryEventDiagnosticDoesNotContainTheCodeOrRecipient() {
        assertThat(
            new RecoveryMail.Message(
                "private@example.test",
                RecoveryPurpose.PASSWORD_RESET,
                "private-code",
                PlatformLanguage.ENGLISH
            ).toString()
        ).doesNotContain("private-code", "private@example.test");
    }
}
