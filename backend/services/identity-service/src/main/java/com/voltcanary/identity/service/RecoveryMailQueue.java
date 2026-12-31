package com.voltcanary.identity.service;

import com.voltcanary.identity.repository.RecoveryMailRepository;
import com.voltcanary.identity.repository.RecoveryMailRepository.Lease;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RecoveryMailQueue {

    private static final int CLAIM_BATCH_SIZE = 1;

    private static final Duration PROCESSING_LEASE_TTL = Duration.ofMinutes(2);
    private static final long INITIAL_RETRY_DELAY_SECONDS = 5L;
    private static final long MAX_RETRY_DELAY_SECONDS = 300;
    private static final int MAX_RETRY_EXPONENT = 6;

    public record Claim(UUID id, String ciphertext, String owner, int attempt) {
        @Override
        public String toString() {
            return "RecoveryMailClaim[id=" + id + "]";
        }

        private Lease lease() {
            return new Lease(id, owner, attempt);
        }
    }

    private final RecoveryMailRepository messages;
    private final RecoveryMailCipher cipher;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enqueue(RecoveryMail.Message message, Instant expires) {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        messages.insert(id, cipher.encrypt(message), now, expires);
        return id;
    }

    @Transactional
    public Claim claim() {
        Instant now = clock.instant();
        messages.deleteExpired(now);
        var due = messages.lockDue(now, now.minus(PROCESSING_LEASE_TTL), CLAIM_BATCH_SIZE);
        if (due.isEmpty()) {
            return null;
        }
        var message = due.getFirst();
        var claim = new Claim(
            message.id(),
            message.ciphertext(),
            UUID.randomUUID().toString(),
            message.attempts() + 1
        );
        messages.claim(claim.lease(), now);
        return claim;
    }

    @Transactional
    public void delivered(Claim claim) {
        messages.delivered(claim.lease());
    }

    @Transactional
    public void failed(Claim claim, String errorCode) {
        long delay = Math.min(
            MAX_RETRY_DELAY_SECONDS,
            INITIAL_RETRY_DELAY_SECONDS << Math.min(MAX_RETRY_EXPONENT, claim.attempt() - 1)
        );
        messages.failed(claim.lease(), clock.instant().plusSeconds(delay), errorCode);
    }
}
