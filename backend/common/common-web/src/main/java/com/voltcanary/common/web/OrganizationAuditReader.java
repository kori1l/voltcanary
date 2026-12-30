package com.voltcanary.common.web;

import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

public class OrganizationAuditReader {
    private final RestClient client;
    private final OrganizationAudit audit;

    public OrganizationAuditReader(OrganizationAudit audit,
        @Value("${DEVICE_SERVICE_URI:http://localhost:8082}") String deviceUrl) {
        this.audit = audit;
        this.client = RestClient.create(deviceUrl);
    }

    public List<OrganizationAudit.Entry> recent(String authorization) {
        UUID workspace = OrganizationSelection.current();
        if (workspace == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        UUID account;
        try {
            account = client.get().uri("/workspaces/{workspace}/resource-accounts/organization/audit/access", workspace)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .retrieve().body(UUID.class);
        } catch (RestClientException invalid) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (account == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return audit.recent(workspace, account);
    }
}
