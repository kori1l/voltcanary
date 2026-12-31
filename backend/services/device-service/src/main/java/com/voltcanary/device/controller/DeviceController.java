package com.voltcanary.device.controller;

import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.common.security.OrganizationCapability;
import com.voltcanary.device.dto.DeviceImportResponse;
import com.voltcanary.device.dto.DeviceRequest;
import com.voltcanary.device.dto.DeviceResponse;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.service.DeviceCsv;
import com.voltcanary.device.service.DeviceReads;
import com.voltcanary.device.service.DeviceService;
import com.voltcanary.device.service.DeviceStatusTransitions;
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
@RequestMapping("/devices")
@RequiredArgsConstructor
public class DeviceController {

    private final DeviceService deviceService;
    private final DeviceReads reads;
    private final DeviceCsv csvExchange;
    private final DeviceStatusTransitions transitions;
    private final AuthenticatedUserResolver userResolver;
    private final com.voltcanary.device.service.DeviceCreation creation;

    @PostMapping
    public DeviceResponse create(
        @RequestHeader HttpHeaders headers,
        @RequestHeader(value = "Idempotency-Key", required = false) String key,
        @Valid @RequestBody DeviceRequest request
    ) {
        return creation.create(user(headers), request, key);
    }

    @PostMapping("/creation-receipts/lookup")
    public org.springframework.http.ResponseEntity<DeviceResponse> receipt(
        @RequestHeader HttpHeaders headers,
        @RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody DeviceRequest request
    ) {
        return creation
            .lookup(user(headers), request, key)
            .map(org.springframework.http.ResponseEntity::ok)
            .orElseGet(() -> org.springframework.http.ResponseEntity.noContent().build());
    }

    @PostMapping(value = "/imports/csv", consumes = MediaType.TEXT_PLAIN_VALUE)
    public DeviceImportResponse importCsv(
        @RequestHeader HttpHeaders headers,
        @RequestBody String csv
    ) {
        return csvExchange.importCsv(user(headers), csv);
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public String exportCsv(@RequestHeader HttpHeaders headers) {
        return csvExchange.exportCsv(user(headers));
    }

    @GetMapping
    public List<DeviceResponse> list(
        @RequestHeader HttpHeaders headers,
        @RequestParam(value = "locationId", required = false) UUID locationId,
        @RequestParam(value = "type", required = false) String type,
        @RequestParam(value = "status", required = false) DeviceStatus status,
        @RequestParam(value = "search", required = false) String search,
        @RequestParam(value = "limit", required = false) Integer limit,
        @RequestParam(value = "offset", required = false) Integer offset
    ) {
        return reads.list(user(headers), locationId, type, status, search, limit, offset);
    }

    @GetMapping("/{id}")
    public DeviceResponse get(@RequestHeader HttpHeaders headers, @PathVariable("id") UUID id) {
        return reads.get(user(headers), id);
    }

    @PatchMapping("/{id}")
    public DeviceResponse update(
        @RequestHeader HttpHeaders headers,
        @PathVariable("id") UUID id,
        @Valid @RequestBody DeviceRequest request
    ) {
        return deviceService.update(user(headers), id, request);
    }

    @DeleteMapping("/{id}")
    public void delete(@RequestHeader HttpHeaders headers, @PathVariable("id") UUID id) {
        transitions.delete(user(headers), id);
    }

    @PostMapping("/{id}/enable")
    public DeviceResponse enable(@RequestHeader HttpHeaders headers, @PathVariable("id") UUID id) {
        return transitions.enable(user(headers), id);
    }

    @PostMapping("/{id}/disable")
    public DeviceResponse disable(@RequestHeader HttpHeaders headers, @PathVariable("id") UUID id) {
        return transitions.disable(user(headers), id);
    }

    @PostMapping("/{id}/decommission")
    public DeviceResponse decommission(
        @RequestHeader HttpHeaders headers,
        @PathVariable("id") UUID id
    ) {
        return transitions.decommission(user(headers), id);
    }

    private AuthenticatedUser user(HttpHeaders headers) {
        return userResolver.resolve(headers, OrganizationCapability.EQUIPMENT);
    }
}
