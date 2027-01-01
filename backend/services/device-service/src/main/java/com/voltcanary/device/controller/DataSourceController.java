package com.voltcanary.device.controller;

import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.device.dto.DataSourceImportResponse;
import com.voltcanary.device.dto.DataSourceRequest;
import com.voltcanary.device.dto.DataSourceResponse;
import com.voltcanary.device.dto.SourceTokenResponse;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.service.DataSourceCsv;
import com.voltcanary.device.service.DataSourceService;
import com.voltcanary.device.service.SourceCredentials;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/devices/{deviceId}/data-sources")
@RequiredArgsConstructor
public class DataSourceController {

    private final DataSourceService dataSourceService;
    private final DataSourceCsv csvExchange;
    private final SourceCredentials credentials;
    private final AuthenticatedUserResolver userResolver;

    @GetMapping
    public List<DataSourceResponse> list(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId
    ) {
        return dataSourceService.list(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId
        );
    }

    @GetMapping("/{dataSourceId}")
    public DataSourceResponse get(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId
    ) {
        return dataSourceService.get(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            dataSourceId
        );
    }

    @PostMapping
    public DataSourceResponse create(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @RequestHeader(value = "Idempotency-Key", required = false) String key,
        @Valid @RequestBody DataSourceRequest request
    ) {
        return dataSourceService.create(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            request,
            key
        );
    }

    @PostMapping(value = "/imports/csv", consumes = MediaType.TEXT_PLAIN_VALUE)
    public DataSourceImportResponse importCsv(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @RequestBody String csv
    ) {
        return csvExchange.importCsv(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            csv
        );
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public String exportCsv(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId
    ) {
        return csvExchange.exportCsv(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId
        );
    }

    @PostMapping("/{dataSourceId}/token")
    public SourceTokenResponse rotateToken(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId
    ) {
        return credentials.rotateToken(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            dataSourceId
        );
    }

    @PostMapping("/{dataSourceId}/token/revoke")
    public void revokeToken(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId
    ) {
        credentials.revokeToken(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            dataSourceId
        );
    }

    @PatchMapping("/{dataSourceId}")
    public DataSourceResponse update(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId,
        @RequestParam(value = "expectedConfigVersion", required = false) Long expectedConfigVersion,
        @Valid @RequestBody DataSourceRequest request
    ) {
        return dataSourceService.update(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            dataSourceId,
            request,
            expectedConfigVersion
        );
    }

    @DeleteMapping("/{dataSourceId}")
    public void disable(
        @RequestHeader HttpHeaders headers,
        @PathVariable("deviceId") UUID deviceId,
        @PathVariable("dataSourceId") UUID dataSourceId
    ) {
        dataSourceService.disable(
            userResolver.resolve(headers, OrganizationCapability.SOURCES),
            deviceId,
            dataSourceId
        );
    }
}
