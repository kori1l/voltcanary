package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.DiagnosticCategory;
import com.voltcanary.aiagent.service.DashboardPreparationRejected;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Composition calls of the dashboard service, with its HTTP answers as failures of this service. */
@RequiredArgsConstructor
public final class DashboardCompositionClient {

    private static final String CAPABILITY_PERIOD = "LAST_1_HOUR";

    private final RestClient dashboards;

    public Map<String, Object> capabilities(List<UUID> devices, String authorization) {
        try {
            return dashboards
                .post()
                .uri("/dashboards/composition/capabilities")
                .header("Authorization", authorization)
                .body(Map.of("deviceIds", devices, "period", CAPABILITY_PERIOD))
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        } catch (RestClientResponseException failure) {
            if (
                failure.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND) ||
                failure.getStatusCode().isSameCodeAs(HttpStatus.FORBIDDEN)
            ) {
                throw AiAgentFailure.DASHBOARD_DATA_NOT_FOUND.because(
                    "Selected dashboard data is unavailable"
                );
            }
            if (failure.getStatusCode().isSameCodeAs(HttpStatus.UNPROCESSABLE_CONTENT)) {
                throw AiAgentFailure.DASHBOARD_DATA_SELECTION_TOO_LARGE.because(
                    "Narrow the dashboard data selection"
                );
            }
            throw AiAgentFailure.DASHBOARD_CAPABILITIES_UNAVAILABLE.because(
                "Dashboard data capabilities unavailable"
            );
        } catch (RestClientException failure) {
            throw AiAgentFailure.DASHBOARD_CAPABILITIES_UNAVAILABLE.because(
                "Dashboard data capabilities unavailable"
            );
        }
    }

    public JsonNode prepare(Map<String, Object> request, String authorization) {
        try {
            return dashboards
                .post()
                .uri("/dashboards/composition/prepare")
                .header("Authorization", authorization)
                .body(request)
                .retrieve()
                .body(JsonNode.class);
        } catch (RestClientResponseException invalid) {
            var responseStatus = invalid.getStatusCode();
            int status = responseStatus.value();
            throw new DashboardPreparationRejected(
                rejectionCategory(responseStatus).name(),
                "COMPOSITION_HTTP_" + status,
                AssistantMessages.DOMAIN_PREPARATION_REJECTED_HTTP.text() +
                    status +
                    AssistantMessages.THE_PREVIOUS_VERSION_HAS_BEEN_PRESERVED.text(),
                responseStatus.isSameCodeAs(HttpStatus.BAD_REQUEST) ||
                    responseStatus.isSameCodeAs(HttpStatus.UNPROCESSABLE_CONTENT)
            );
        } catch (RestClientException invalid) {
            throw new DashboardPreparationRejected(
                DiagnosticCategory.DEPENDENCY.name(),
                "COMPOSITION_UNAVAILABLE",
                AssistantMessages.DOMAIN_PREPARATION_UNAVAILABLE_THE_PREVIOUS_VERSION_HAS_BEEN_PRESERVED.text(),
                false
            );
        }
    }

    private static DiagnosticCategory rejectionCategory(HttpStatusCode status) {
        if (
            status.isSameCodeAs(HttpStatus.UNAUTHORIZED) ||
            status.isSameCodeAs(HttpStatus.FORBIDDEN)
        ) {
            return DiagnosticCategory.ACCESS;
        }
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return DiagnosticCategory.RESOURCE;
        }
        return status.is5xxServerError()
            ? DiagnosticCategory.DEPENDENCY
            : DiagnosticCategory.INVALID_PLAN;
    }
}
