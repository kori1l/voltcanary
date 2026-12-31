package com.voltcanary.alert.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.alert.adapter.DashboardReadAuthorization;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.repository.DashboardIncidentRepository;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class DashboardEvidenceReads {

    private final DashboardReadAuthorization access;
    private final DashboardIncidentRepository repository;
    private final String serviceToken;

    public DashboardEvidenceReads(
        DashboardReadAuthorization access,
        DashboardIncidentRepository repository,
        AlertInternalProperties properties
    ) {
        this.access = access;
        this.repository = repository;
        this.serviceToken = properties.getServiceToken();
    }

    public ObjectNode read(String token, String authorization, DashboardOwnerReadRequest request) {
        return repository.read(request, access.authorize(token, authorization, request));
    }

    public ObjectNode workspace(
        String authorization,
        UUID workspace,
        DashboardOwnerReadRequest request
    ) {
        if (request == null || !workspace.equals(request.workspaceId())) {
            throw new ApplicationFailure(
                AlertFailure.WORKSPACE_CONTEXT_MISMATCH,
                "Explicit workspace context required"
            );
        }
        return read(serviceToken, authorization, request);
    }
}
