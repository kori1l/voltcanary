package com.voltcanary.device.controller;

import com.voltcanary.device.config.InternalServiceAuth;
import com.voltcanary.device.dto.DashboardScopeRequest;
import com.voltcanary.device.dto.DashboardScopeResponse;
import com.voltcanary.device.dto.ReadableResources;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.service.DashboardScopeReadService;
import com.voltcanary.device.service.ReadableResourceQueries;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DashboardScopeController {

    private final InternalServiceAuth internal;
    private final AuthenticatedUserResolver users;
    private final DashboardScopeReadService scopes;
    private final ReadableResourceQueries readable;

    @PostMapping("/internal/dashboard/scope")
    public DashboardScopeResponse scope(
        @RequestHeader(value = InternalServiceAuth.HEADER, required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody DashboardScopeRequest request
    ) {
        internal.require(token);
        return scopes.read(signedActor(authorization), request);
    }

    @PostMapping("/internal/dashboard/readable-resources")
    public ReadableResources readable(
        @RequestHeader(value = InternalServiceAuth.HEADER, required = false) String token,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody ReadableResources request
    ) {
        internal.require(token);
        return readable.read(signedActor(authorization), request);
    }

    private AuthenticatedUser signedActor(String authorization) {
        HttpHeaders signedActorOnly = new HttpHeaders();
        if (authorization != null) {
            signedActorOnly.set(HttpHeaders.AUTHORIZATION, authorization);
        }
        return users.resolve(signedActorOnly);
    }
}
