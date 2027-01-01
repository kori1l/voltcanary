package com.voltcanary.identity.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.identity.IdentityAccountLifecycleEvent;
import com.voltcanary.identity.domain.User;
import com.voltcanary.identity.repository.IdentityOutboxRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class IdentityLifecycleOutboxService {

    public static final String TOPIC = "identity.account-lifecycle.v1";

    private final IdentityOutboxRepository outbox;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void enqueueAccountLifecycle(User user) {
        Instant now = clock.instant();
        UUID eventId = UUID.randomUUID();
        IdentityAccountLifecycleEvent event = new IdentityAccountLifecycleEvent(
            eventId,
            "v1",
            user.getId(),
            user.getEmail(),
            IdentityAccountProjection.status(user.getStatus()),
            now,
            null,
            "identity-service",
            user.getId()
        );
        outbox.insert(eventId, TOPIC, user.getId().toString(), payload(event), now);
    }

    private String payload(IdentityAccountLifecycleEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                "Failed to serialize identity lifecycle event",
                exception
            );
        }
    }
}
