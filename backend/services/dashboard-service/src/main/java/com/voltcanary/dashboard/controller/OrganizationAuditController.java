package com.voltcanary.dashboard.controller;

import com.voltcanary.common.web.OrganizationAudit;
import com.voltcanary.common.web.OrganizationAuditReader;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Import(OrganizationAuditReader.class)
public class OrganizationAuditController {

    private final OrganizationAuditReader reader;

    @GetMapping("/dashboards/organization-audit")
    public List<OrganizationAudit.Entry> recent(
        @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization
    ) {
        return reader.recent(authorization);
    }
}
