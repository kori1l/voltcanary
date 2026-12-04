package com.voltcanary.aiagent.dto;

import com.voltcanary.aiagent.model.ActionExecutionStatus;
import java.util.Map;
import java.util.UUID;

public record ActionExecutionResponse(
    UUID actionId,
    String tool,
    ActionExecutionStatus status,
    Map<String, Object> result,
    String error
) {}
