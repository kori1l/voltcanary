package com.voltcanary.dashboard.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.application.DefinitionValidation;
import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.query.CompactDashboardEvidence;
import com.voltcanary.dashboard.query.DashboardWidgetQueries;
import com.voltcanary.dashboard.query.WidgetManifests;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequiredArgsConstructor
public class DashboardQueryController {

    private final DashboardOwnership ownership;
    private final DashboardWidgetQueries queries;
    private final DashboardPanelStream stream;
    private final WidgetManifests manifests;
    private final DefinitionValidation validation;
    private final ObjectMapper mapper;
    private final CompactDashboardEvidence compact;

    @ModelAttribute
    public void privateEvidenceHeaders(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @GetMapping("/dashboard-widget-types")
    public List<QueryTypes.Manifest> catalog(
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        ownership.resolveReadOnly(authorization);
        return manifests.all();
    }

    @PostMapping("/dashboards/{id}/query")
    public QueryTypes.Batch query(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestBody JsonNode body
    ) {
        return execute(authorization, id, body, false);
    }

    @PostMapping("/dashboards/{id}/query-validation")
    public QueryTypes.Batch validate(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestBody JsonNode body
    ) {
        return execute(authorization, id, body, true);
    }

    @PostMapping(
        value = "/dashboards/{id}/query-progressive",
        produces = DashboardPanelStream.CONTENT_TYPE
    )
    public StreamingResponseBody progressive(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestBody JsonNode body,
        HttpServletResponse response
    ) {
        var actor = ownership.resolveReadOnly(authorization);
        validation.validatePayload(body);
        var request = decode(body);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Accel-Buffering", "no");
        response.setContentType(DashboardPanelStream.CONTENT_TYPE);
        return output -> stream.write(authorization, actor, id, request, output);
    }

    private QueryTypes.Batch execute(
        String authorization,
        UUID id,
        JsonNode body,
        boolean validateOnly
    ) {
        var actor = ownership.resolveReadOnly(authorization);
        validation.validatePayload(body);
        var request = decode(body);
        var batch = queries.query(authorization, actor, id, request, validateOnly);
        return batch;
    }

    private DashboardWidgetQueries.Request decode(JsonNode body) {
        try {
            return mapper
                .readerFor(DashboardWidgetQueries.Request.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .readValue(body);
        } catch (IOException | IllegalArgumentException exception) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unsupported query request fields"
            );
        }
    }

    @GetMapping("/dashboards/{id}/query-snapshots/{hash}/panels/{widgetId}")
    public QueryTypes.Panel details(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @PathVariable("hash") String hash,
        @PathVariable("widgetId") String widgetId
    ) {
        return compact.details(
            authorization,
            ownership.resolveReadOnly(authorization),
            id,
            hash,
            widgetId,
            queries
        );
    }
}
