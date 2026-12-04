package com.voltcanary.device.dto;

import com.voltcanary.common.events.identity.AccountStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;

public record AccountLifecycleRequest(@Email String email, @NotNull AccountStatus status) {}
