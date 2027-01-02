package com.voltcanary.identity.service;

import com.voltcanary.common.web.PlatformLanguage;
import com.voltcanary.identity.config.IdentityAuthProperties;
import com.voltcanary.identity.domain.IdentityFailure;
import com.voltcanary.identity.domain.RecoveryPurpose;
import com.voltcanary.identity.i18n.IdentityMessages;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Persists encrypted delivery in the same transaction as the recovery token. */
@Service
@Slf4j
public class RecoveryMail {

    public record Message(
        String email,
        RecoveryPurpose purpose,
        String code,
        PlatformLanguage language
    ) {
        @Override
        public String toString() {
            return "RecoveryMessage[purpose=" + purpose + "]";
        }
    }

    public record Queued(UUID id) {}

    private final ObjectProvider<JavaMailSender> senders;
    private final ApplicationEventPublisher events;
    private final Executor executor;
    private final RecoveryMailQueue queue;
    private final RecoveryMailCipher cipher;
    private final RecoveryMailDelivery delivery;
    private final IdentityAuthProperties properties;
    private final Clock clock;

    public RecoveryMail(
        ObjectProvider<JavaMailSender> senders,
        ApplicationEventPublisher events,
        @Qualifier("recoveryMailExecutor") Executor executor,
        RecoveryMailQueue queue,
        RecoveryMailCipher cipher,
        RecoveryMailDelivery delivery,
        IdentityAuthProperties properties,
        Clock clock
    ) {
        this.senders = senders;
        this.events = events;
        this.executor = executor;
        this.queue = queue;
        this.cipher = cipher;
        this.delivery = delivery;
        this.properties = properties;
        this.clock = clock;
    }

    public void requireConfigured() {
        JavaMailSender sender = senders.getIfAvailable();
        if (
            sender == null ||
            (sender instanceof JavaMailSenderImpl configured &&
                (configured.getHost() == null || configured.getHost().isBlank()))
        ) {
            throw IdentityFailure.RECOVERY_MAIL_UNAVAILABLE.because(
                IdentityMessages.RECOVERY_MAIL_UNAVAILABLE
            );
        }
        cipher.requireConfigured();
    }

    /** The message keeps the language of this request, because a worker sends it later. */
    public void queue(String email, RecoveryPurpose purpose, String code) {
        long ttl = switch (purpose) {
            case PASSWORD_RESET -> properties.getPasswordResetTokenTtlSeconds();
            case EMAIL_VERIFICATION -> properties.getEmailVerificationTokenTtlSeconds();
        };
        UUID id = queue.enqueue(
            new Message(email, purpose, code, PlatformLanguage.current()),
            clock.instant().plusSeconds(ttl)
        );
        events.publishEvent(new Queued(id));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void committed(Queued event) {
        try {
            executor.execute(delivery::deliverDue);
        } catch (RuntimeException unavailable) {
            // The durable row remains available to the scheduled worker.
            log.warn(
                "recoveryMailDispatchDeferred id={} reasonCode={}",
                event.id(),
                unavailable.getClass().getSimpleName()
            );
        }
    }
}
