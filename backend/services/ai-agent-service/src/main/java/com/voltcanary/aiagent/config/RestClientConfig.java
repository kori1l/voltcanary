package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.service.ReviewedDeviceBatch;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.common.web.PlatformLanguage;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    RestClient.Builder restClientBuilder(
        AiAgentProperties properties,
        @Value("${INTERNAL_SERVICE_TOKEN}") String token
    ) {
        var services = properties.getServices();
        var owners = List.of(
            services.getDeviceBaseUrl(),
            services.getAlertBaseUrl(),
            services.getDashboardBaseUrl(),
            services.getTelemetryBaseUrl(),
            services.getSimulatorBaseUrl()
        )
            .stream()
            .map(URI::create)
            .toList();
        return JacksonRestClients.builder().requestInterceptor((request, body, execution) -> {
            if (
                request.getURI().getPath().equals("/devices") &&
                URI.create(services.getDeviceBaseUrl())
                    .getAuthority()
                    .equals(request.getURI().getAuthority())
            ) {
                ReviewedDeviceBatch.forward(request.getHeaders(), token);
            }
            boolean owned = owners
                .stream()
                .anyMatch(
                    owner ->
                        owner.getScheme().equals(request.getURI().getScheme()) &&
                        owner.getAuthority().equals(request.getURI().getAuthority())
                );
            if (owned) {
                // The owner words its rejections, which the assistant shows to the same person.
                request
                    .getHeaders()
                    .set(HttpHeaders.ACCEPT_LANGUAGE, PlatformLanguage.current().code());
            }
            var workspace = OrganizationSelection.current();
            if (workspace != null && owned) {
                request.getHeaders().set(OrganizationSelection.HEADER, workspace.toString());
                request
                    .getHeaders()
                    .set(
                        OrganizationSelection.AGENT_CORRELATION,
                        AssistantTrace.requestId().orElseGet(UUID::randomUUID).toString()
                    );
                request.getHeaders().set(OrganizationSelection.AGENT_PROOF, token);
            }
            return execution.execute(request, body);
        });
    }
}
