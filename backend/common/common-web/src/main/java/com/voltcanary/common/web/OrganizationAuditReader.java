package com.voltcanary.common.web;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

public class OrganizationAuditReader {

    /** Every other failure is an outage of the owner and says nothing about access. */
    private static final Set<Integer> REFUSALS = Set.of(
        HttpStatus.UNAUTHORIZED.value(),
        HttpStatus.FORBIDDEN.value(),
        HttpStatus.NOT_FOUND.value()
    );

    private final RestClient client;
    private final OrganizationAudit audit;

    public OrganizationAuditReader(
        OrganizationAudit audit,
        @Value("${DEVICE_SERVICE_URI:http://localhost:8082}") String deviceUrl,
        @Value("${app.internal.organization-audit-timeout:5s}") Duration timeout
    ) {
        this.audit = audit;
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(timeout).build()
        );
        factory.setReadTimeout(timeout);
        this.client = JacksonRestClients.builder()
            .baseUrl(deviceUrl)
            .requestFactory(factory)
            .build();
    }

    public List<OrganizationAudit.Entry> recent(String authorization) {
        UUID workspace = OrganizationSelection.current();
        if (workspace == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        UUID account = authorizedAccount(workspace, authorization);
        if (account == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return audit.recent(workspace, account);
    }

    private UUID authorizedAccount(UUID workspace, String authorization) {
        try {
            return client
                .get()
                .uri(
                    "/workspaces/{workspace}/resource-accounts/organization/audit/access",
                    workspace
                )
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .retrieve()
                .body(UUID.class);
        } catch (RestClientResponseException answered) {
            throw new ResponseStatusException(
                REFUSALS.contains(answered.getStatusCode().value())
                    ? HttpStatus.FORBIDDEN
                    : HttpStatus.SERVICE_UNAVAILABLE
            );
        } catch (RestClientException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
}
