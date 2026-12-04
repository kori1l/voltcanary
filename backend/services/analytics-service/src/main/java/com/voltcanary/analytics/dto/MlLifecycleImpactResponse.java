package com.voltcanary.analytics.dto;

import com.voltcanary.analytics.domain.MlLifecycleAction;
import java.util.List;
import java.util.Map;

public record MlLifecycleImpactResponse(
    MlLifecycleAction action,
    boolean blocked,
    String message,
    List<Map<String, Object>> dependencies
) {}
