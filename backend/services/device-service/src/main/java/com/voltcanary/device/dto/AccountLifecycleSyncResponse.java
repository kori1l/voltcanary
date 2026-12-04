package com.voltcanary.device.dto;

import com.voltcanary.common.events.identity.AccountStatus;
import java.util.UUID;

public record AccountLifecycleSyncResponse(UUID accountId, AccountStatus status) {}
