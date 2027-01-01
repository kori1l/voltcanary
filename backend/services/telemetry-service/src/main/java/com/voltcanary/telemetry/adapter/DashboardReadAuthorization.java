package com.voltcanary.telemetry.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.common.web.DashboardScopeAuthorization;
import com.voltcanary.telemetry.config.TelemetryAuthorizationProperties;
import com.voltcanary.telemetry.service.DashboardScopes;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class DashboardReadAuthorization implements DashboardScopes {

    private final DashboardScopeAuthorization protocol;

    public DashboardReadAuthorization(
        TelemetryAuthorizationProperties properties,
        ObjectMapper mapper
    ) {
        protocol = new DashboardScopeAuthorization(
            properties.getInternalServiceToken(),
            properties.getDeviceServiceBaseUrl(),
            properties.getTimeout(),
            mapper,
            ResourceAction.TELEMETRY_READ,
            "[A-Za-z][A-Za-z0-9_.]{0,99}"
        );
    }

    @Override
    public List<UUID> authorize(
        String token,
        String authorization,
        DashboardOwnerReadRequest request
    ) {
        return protocol.authorize(token, authorization, request);
    }

    @Override
    public JsonNode renewedScope(
        String token,
        String authorization,
        DashboardOwnerReadRequest request
    ) {
        return protocol.renewedScope(token, authorization, request);
    }
}
