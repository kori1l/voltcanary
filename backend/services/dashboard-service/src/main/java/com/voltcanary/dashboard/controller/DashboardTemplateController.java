package com.voltcanary.dashboard.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.application.DefinitionValidation;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.templates.DashboardTaskTemplates;
import com.voltcanary.dashboard.templates.DashboardTemplatePreparation;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class DashboardTemplateController {

    private final DashboardOwnership ownership;
    private final DashboardTaskTemplates templates;
    private final DashboardTemplatePreparation preparation;
    private final ObjectMapper mapper;
    private final DefinitionValidation validation;

    @GetMapping("/dashboard-templates")
    public List<DashboardTaskTemplates.Template> list(
        @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        ownership.resolveReadOnly(authorization);
        return templates.catalog();
    }

    @PostMapping("/dashboard-templates/{id}/prepare")
    public DashboardTemplatePreparation.Prepared prepare(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") String id,
        @RequestBody JsonNode body
    ) {
        var actor = ownership.resolveReadOnly(authorization);
        validation.validatePayload(body);
        try {
            var request = mapper
                .readerFor(DashboardTemplatePreparation.Request.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .readValue(body);
            return preparation.prepare(
                actor,
                authorization,
                id,
                (DashboardTemplatePreparation.Request) request
            );
        } catch (IOException invalid) {
            throw new DashboardFailure(
                DashboardFailureCode.VALIDATION_ERROR,
                "Unsupported template intent fields or values"
            );
        }
    }
}
