package com.voltcanary.dashboard.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.application.DefinitionValidation;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.query.WidgetManifests;
import com.voltcanary.dashboard.templates.DashboardCompositionPreparation;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DashboardCompositionController {

    private final DashboardOwnership ownership;
    private final DefinitionValidation validation;
    private final DashboardCompositionPreparation preparation;
    private final ObjectMapper mapper;
    private final WidgetManifests manifests;

    @GetMapping("/dashboards/composition/widget-types")
    public List<Map<String, Object>> types(
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        ownership.resolveReadOnly(authorization);
        return manifests
            .all()
            .stream()
            .filter(item -> item.supported())
            .map(item ->
                Map.<String, Object>ofEntries(
                    Map.entry("type", item.type()),
                    Map.entry("typeVersion", item.typeVersion()),
                    Map.entry("title", item.title()),
                    Map.entry("description", item.description()),
                    Map.entry("reducers", item.reducers()),
                    Map.entry("units", item.units()),
                    Map.entry("timeBasis", item.timeBasis()),
                    Map.entry("maxSeries", item.maxSeries()),
                    Map.entry("maxRows", item.maxRows()),
                    Map.entry("maxDetailDevices", item.maxDetailDevices()),
                    Map.entry("sizeConstraints", item.sizeConstraints()),
                    Map.entry("visualizations", item.visualizations()),
                    Map.entry("capabilities", item.capabilities())
                )
            )
            .toList();
    }

    @PostMapping("/dashboards/composition/prepare")
    public DashboardCompositionPreparation.Prepared prepare(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestBody JsonNode body,
        HttpServletResponse response
    ) {
        response.setHeader("Cache-Control", "no-store");
        var actor = ownership.resolveReadOnly(authorization);
        validation.validatePayload(body);
        for (JsonNode widget : body.path("widgets")) {
            for (String flag : List.of(
                "showTitle",
                "showMapDetails",
                "showMapNotices",
                "compact"
            )) {
                if (widget.hasNonNull(flag) && !widget.path(flag).isBoolean()) {
                    throw new DashboardFailure(
                        DashboardFailureCode.VALIDATION_ERROR,
                        "Visibility must be a boolean",
                        flag
                    );
                }
            }
        }
        try {
            DashboardCompositionPreparation.Request request = mapper
                .readerFor(DashboardCompositionPreparation.Request.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .readValue(body);
            return preparation.prepare(actor, authorization, request);
        } catch (IOException invalid) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unsupported composition fields or values"
            );
        }
    }
}
