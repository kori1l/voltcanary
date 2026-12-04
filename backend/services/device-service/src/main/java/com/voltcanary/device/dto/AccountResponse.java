package com.voltcanary.device.dto;

import com.voltcanary.common.events.identity.AccountStatus;
import java.util.UUID;

public record AccountResponse(UUID id, UUID userId, String name, AccountStatus status) {}
