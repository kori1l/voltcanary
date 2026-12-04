package com.voltcanary.analytics.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.config.AnalyticsAuthorizationProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.common.security.ResourceAction;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import com.voltcanary.common.web.DashboardScopeAuthorization;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class DashboardReadAuthorization {

    private final DashboardScopeAuthorization protocol;

    public DashboardReadAuthorization(
        AnalyticsAuthorizationProperties properties,
        AnalyticsInternalProperties internal,
        ObjectMapper mapper
    ) {
        protocol = new DashboardScopeAuthorization(
            internal.getServiceToken(),
            properties.getDeviceServiceBaseUrl(),
            properties.getTimeout(),
            mapper,
            ResourceAction.ANALYTICS_READ,
            "[A-Za-z][A-Za-z0-9_]{0,99}"
        );
    }

    public List<UUID> authorize(
        String token,
        String authorization,
        DashboardOwnerReadRequest request
    ) {
        return protocol.authorize(token, authorization, request);
    }

    public JsonNode renewedScope(
        String token,
        String authorization,
        DashboardOwnerReadRequest request
    ) {
        return protocol.renewedScope(token, authorization, request);
    }
}
