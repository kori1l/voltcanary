package com.voltcanary.aiagent.dto;

import com.voltcanary.aiagent.domain.ProviderTestStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ModelProviderResponse(
    UUID id,
    String name,
    String providerType,
    String status,
    boolean isDefault,
    String baseUrl,
    String authType,
    String maskedSecretHint,
    ProviderTestStatus lastTestStatus,
    String lastTestMessage,
    Instant lastTestAt,
    List<ModelConfigResponse> models,
    Instant createdAt,
    Instant updatedAt
) {}
