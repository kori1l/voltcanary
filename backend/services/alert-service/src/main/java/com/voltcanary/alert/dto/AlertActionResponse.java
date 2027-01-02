package com.voltcanary.alert.dto;

import com.voltcanary.common.events.alert.AlertStatus;
import java.util.UUID;

public record AlertActionResponse(AlertStatus status, UUID alertId) {}
