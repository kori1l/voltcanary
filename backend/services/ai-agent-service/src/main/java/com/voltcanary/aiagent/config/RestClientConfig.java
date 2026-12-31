package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.settings.AiAgentProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    RestClient.Builder restClientBuilder(
        AiAgentProperties properties,
        @org.springframework.beans.factory.annotation.Value(
            "${INTERNAL_SERVICE_TOKEN}"
        ) String token
    ) {
        var services = properties.getServices();
        var owners = java.util.List.of(
            services.getDeviceBaseUrl(),
            services.getAlertBaseUrl(),
            services.getDashboardBaseUrl(),
            services.getTelemetryBaseUrl(),
            services.getSimulatorBaseUrl()
        )
            .stream()
            .map(java.net.URI::create)
            .toList();
        return com.voltcanary.common.web.JacksonRestClients.builder().requestInterceptor(
            (request, body, execution) -> {
                if (
                    request.getURI().getPath().equals("/devices") &&
                    java.net.URI.create(services.getDeviceBaseUrl())
                        .getAuthority()
                        .equals(request.getURI().getAuthority())
                ) {
                    com.voltcanary.aiagent.service.ReviewedDeviceBatch.forward(
                        request.getHeaders(),
                        token
                    );
                }
                var workspace = com.voltcanary.common.web.OrganizationSelection.current();
                if (
                    workspace != null &&
                    owners
                        .stream()
                        .anyMatch(
                            owner ->
                                owner.getScheme().equals(request.getURI().getScheme()) &&
                                owner.getAuthority().equals(request.getURI().getAuthority())
                        )
                ) {
                    request
                        .getHeaders()
                        .set(
                            com.voltcanary.common.web.OrganizationSelection.HEADER,
                            workspace.toString()
                        );
                    request
                        .getHeaders()
                        .set(
                            com.voltcanary.common.web.OrganizationSelection.AGENT_CORRELATION,
                            com.voltcanary.aiagent.trace.AssistantTrace.requestId()
                                .orElseGet(java.util.UUID::randomUUID)
                                .toString()
                        );
                    request
                        .getHeaders()
                        .set(com.voltcanary.common.web.OrganizationSelection.AGENT_PROOF, token);
                }
                return execution.execute(request, body);
            }
        );
    }
}
