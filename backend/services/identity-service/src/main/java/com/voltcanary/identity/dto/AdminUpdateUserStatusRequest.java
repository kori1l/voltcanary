package com.voltcanary.identity.dto;

import com.voltcanary.common.events.identity.UserStatus;
import jakarta.validation.constraints.NotNull;

public record AdminUpdateUserStatusRequest(@NotNull UserStatus status) {}
