package com.voltcanary.analytics.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.domain.MlDeploymentAuditEvent;
import com.voltcanary.analytics.repository.MlDeploymentAuditEventRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MlDeploymentAuditWriter {

    private final MlDeploymentAuditEventRepository auditRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public void audit(
        UUID accountId,
        UUID actorId,
        UUID modelVersionId,
        UUID policyId,
        String action,
        Map<String, Object> details
    ) {
        MlDeploymentAuditEvent event = new MlDeploymentAuditEvent();
        event.setId(UUID.randomUUID());
        event.setAccountId(accountId);
        event.setModelVersionId(modelVersionId);
        event.setPolicyId(policyId);
        event.setAction(action);
        event.setDetailsJson(writeJson(details));
        event.setActorId(actorId);
        event.setCreatedAt(clock.instant());
        auditRepository.save(event);
    }

    public String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new ApplicationFailure(
                AnalyticsFailure.METADATA_NOT_SERIALIZABLE,
                "Could not serialize ML registry audit details"
            );
        }
    }
}
