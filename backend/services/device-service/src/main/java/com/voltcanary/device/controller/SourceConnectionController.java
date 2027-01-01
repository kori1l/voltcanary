package com.voltcanary.device.controller;

import com.voltcanary.common.events.device.DataSourceProtocol;
import com.voltcanary.device.dto.SourceConnectionMatch;
import com.voltcanary.device.security.AuthenticatedUserResolver;
import com.voltcanary.device.service.SourceConnections;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SourceConnectionController {

    private final SourceConnections sources;
    private final AuthenticatedUserResolver userResolver;

    public record Lookup(@NotNull DataSourceProtocol protocol, Map<String, Object> adapterConfig) {}

    @PostMapping("/devices/data-source-matches")
    public List<SourceConnectionMatch> find(
        @RequestHeader HttpHeaders headers,
        @Valid @RequestBody Lookup request
    ) {
        return sources.findConnections(
            userResolver.resolve(headers),
            request.protocol(),
            request.adapterConfig()
        );
    }
}
