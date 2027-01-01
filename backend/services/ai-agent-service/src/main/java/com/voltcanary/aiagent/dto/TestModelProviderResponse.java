package com.voltcanary.aiagent.dto;

import com.voltcanary.aiagent.domain.ProviderTestStatus;
import java.time.Instant;

public record TestModelProviderResponse(
    ProviderTestStatus status,
    String message,
    String providerType,
    String modelId,
    Integer latencyMs,
    Instant testedAt
) {}
