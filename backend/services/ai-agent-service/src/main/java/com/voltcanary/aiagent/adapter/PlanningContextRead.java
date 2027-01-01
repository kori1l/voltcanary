package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeType;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.trace.AssistantTrace;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

public final class PlanningContextRead {

    private PlanningContextRead() {}

    public static JsonNode read(
        RestClient client,
        String path,
        String authorization,
        boolean accountSetup
    ) {
        return read(client, path, authorization, accountSetup, JsonNode.class);
    }

    public static <T> T read(
        RestClient client,
        String path,
        String authorization,
        boolean accountSetup,
        Class<T> responseType
    ) {
        try (var trace = AssistantTrace.start("CONTEXT_READ", Map.of("path", path))) {
            try {
                var response = client
                    .get()
                    .uri(path)
                    .header("Authorization", authorization)
                    .retrieve()
                    .body(responseType);
                trace.success(Map.of("responseKind", responseKind(response)));
                return response;
            } catch (RestClientResponseException failure) {
                trace.failure("CONTEXT_HTTP_" + failure.getStatusCode().value(), Map.of());
                if (
                    accountSetup && failure.getStatusCode().value() == HttpStatus.CONFLICT.value()
                ) {
                    throw AiAgentFailure.ACCOUNT_SETUP_REQUIRED.because("ACCOUNT_SETUP_REQUIRED");
                }
                if (failure.getStatusCode().is4xxClientError()) {
                    throw AiAgentFailure.RESOURCE_UNAVAILABLE.because(
                        "Resource selection unavailable"
                    );
                }
                throw AiAgentFailure.CONTEXT_UNAVAILABLE.because("Authorized context unavailable");
            } catch (RestClientException failure) {
                trace.failure("CONTEXT_UNAVAILABLE", Map.of());
                throw AiAgentFailure.CONTEXT_UNAVAILABLE.because("Authorized context unavailable");
            }
        }
    }

    private static String responseKind(Object response) {
        if (response == null) {
            return "EMPTY";
        }
        return response instanceof JsonNode node
            ? node.getNodeType().name()
            : JsonNodeType.OBJECT.name();
    }
}
