package com.voltcanary.identity.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.identity.security.UserRoleJsonDeserializer;
import jakarta.validation.constraints.NotNull;

public record AdminUpdateUserRoleRequest(
    @NotNull @JsonDeserialize(using = UserRoleJsonDeserializer.class) UserRole role
) {}
