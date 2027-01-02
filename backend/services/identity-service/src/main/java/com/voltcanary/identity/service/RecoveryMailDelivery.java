package com.voltcanary.identity.service;

import com.voltcanary.identity.config.IdentityAuthProperties;
import com.voltcanary.identity.domain.RecoveryPurpose;
import com.voltcanary.identity.i18n.IdentityMessages;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class RecoveryMailDelivery {

    private static final int MAX_DELIVERIES_PER_SCAN = 10;

    private final RecoveryMailQueue queue;
    private final RecoveryMailCipher cipher;
    private final ObjectProvider<JavaMailSender> senders;
    private final String from;

    public RecoveryMailDelivery(
        RecoveryMailQueue queue,
        RecoveryMailCipher cipher,
        ObjectProvider<JavaMailSender> senders,
        IdentityAuthProperties properties
    ) {
        this.queue = queue;
        this.cipher = cipher;
        this.senders = senders;
        from = properties.getMailFrom();
    }

    @Scheduled(
        initialDelayString = "${app.auth.mail-delivery.initial-delay:5s}",
        fixedDelayString = "${app.auth.mail-delivery.delay:5s}"
    )
    public void deliverDue() {
        for (int count = 0; count < MAX_DELIVERIES_PER_SCAN; count++) {
            var claim = queue.claim();
            if (claim == null) {
                return;
            }
            try {
                var payload = cipher.decrypt(claim.ciphertext());
                var message = new SimpleMailMessage();
                message.setFrom(from);
                message.setTo(payload.email());
                message.setSubject(subject(payload.purpose()).text(payload.language()));
                message.setText(body(payload.purpose()).text(payload.language(), payload.code()));
                senders.getObject().send(message);
                queue.delivered(claim);
            } catch (RuntimeException unavailable) {
                queue.failed(claim, unavailable.getClass().getSimpleName());
                log.warn(
                    "recoveryMailDeliveryDeferred id={} reasonCode={}",
                    claim.id(),
                    unavailable.getClass().getSimpleName()
                );
            }
        }
    }

    private static IdentityMessages subject(RecoveryPurpose purpose) {
        return switch (purpose) {
            case PASSWORD_RESET -> IdentityMessages.MAIL_PASSWORD_RESET_SUBJECT;
            case EMAIL_VERIFICATION -> IdentityMessages.MAIL_EMAIL_VERIFICATION_SUBJECT;
        };
    }

    private static IdentityMessages body(RecoveryPurpose purpose) {
        return switch (purpose) {
            case PASSWORD_RESET -> IdentityMessages.MAIL_PASSWORD_RESET_BODY;
            case EMAIL_VERIFICATION -> IdentityMessages.MAIL_EMAIL_VERIFICATION_BODY;
        };
    }
}
