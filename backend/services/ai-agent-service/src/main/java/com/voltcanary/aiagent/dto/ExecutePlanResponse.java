package com.voltcanary.aiagent.dto;

import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import java.util.List;
import java.util.UUID;

public record ExecutePlanResponse(
    UUID planId,
    ReviewedPlanStatus status,
    List<ActionExecutionResponse> actions
) {}
