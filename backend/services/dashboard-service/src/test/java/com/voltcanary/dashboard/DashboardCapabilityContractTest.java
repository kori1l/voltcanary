package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution;
import com.voltcanary.dashboard.controller.DashboardCapabilitiesController;
import com.voltcanary.dashboard.domain.CapabilityPeriod;
import com.voltcanary.dashboard.domain.CapabilityPurpose;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDataChoices;
import com.voltcanary.dashboard.domain.WidgetCapabilities;
import com.voltcanary.dashboard.port.DashboardOwnership;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DashboardCapabilityContractTest {

    @ParameterizedTest
    @ValueSource(strings = { "number", "boolean", "string", "coordinates", "domain-facts" })
    void capabilityValueTypesRetainTheirOwnWireVocabulary(String value) throws Exception {
        var json = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(
            choiceWithFamily("\"DOMAIN_EVIDENCE\"")
        );
        json.put("valueType", value);
        var choice = mapper.treeToValue(json, DashboardDataChoices.Choice.class);
        assertThat(mapper.valueToTree(choice).path("valueType").textValue()).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "null",
            "true",
            "\"decimal\"",
            "\"point\"",
            "\"spatial_ref\"",
            "\"instant\"",
        }
    )
    void ownerOnlyAndMalformedValueTypesCannotBecomeCapabilityTypes(String value) throws Exception {
        var json = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(
            choiceWithFamily("\"DOMAIN_EVIDENCE\"")
        );
        json.set("valueType", mapper.readTree(value));
        assertThatThrownBy(() ->
            mapper.treeToValue(json, DashboardDataChoices.Choice.class)
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "true", "null", "\"0\"", "\"CONFIRMED\"", "\"AVAILABLE\"" })
    void observationSourceAndHistoryStatesRejectMalformedOrUnprovenStates(
        String value
    ) throws Exception {
        for (String field : List.of("currentStatus", "sourceFreshness", "historyStatus")) {
            var json = mapper.readTree(choiceWithFamily("\"DOMAIN_EVIDENCE\""));
            ((com.fasterxml.jackson.databind.node.ObjectNode) json).set(
                field,
                mapper.readTree(value)
            );
            assertThatThrownBy(() ->
                mapper.treeToValue(json, DashboardDataChoices.Choice.class)
            ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        }
    }

    private String choiceWithFamily(String familyJson) {
        return (
            "{\"family\":" +
            familyJson +
            ",\"valueType\":\"number\",\"currentStatus\":\"UNKNOWN\",\"sourceFreshness\":\"UNKNOWN\",\"historyStatus\":\"UNKNOWN\"}"
        );
    }

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final DashboardOwnership ownership = mock(DashboardOwnership.class);
    private final DashboardCapabilityResolution resolver = mock(
        DashboardCapabilityResolution.class
    );
    private final org.springframework.test.web.servlet.MockMvc mvc =
        MockMvcBuilders.standaloneSetup(new DashboardCapabilitiesController(ownership, resolver))
            .setControllerAdvice(
                new com.voltcanary.dashboard.controller.DashboardErrorHandler(
                    java.time.Clock.systemUTC()
                )
            )
            .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
            .build();

    @ParameterizedTest
    @ValueSource(
        strings = { "0", "1", "true", "\"0\"", "\"UNKNOWN\"", "\"MONTH_TO_DATE\"", "\"FRESH\"" }
    )
    void malformedRequestDiscriminatorsFailInActualControllerBindingBeforeAnyOwnerRead(
        String value
    ) throws Exception {
        for (String field : List.of("period", "purpose")) {
            var body =
                "{\"deviceIds\":[\"00000000-0000-0000-0000-000000000001\"],\"" +
                field +
                "\":" +
                value +
                "}";
            var response = mvc
                .perform(
                    post("/dashboards/composition/capabilities")
                        .header("Authorization", "auth")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                )
                .andReturn()
                .getResponse();
            assertThat(response.getStatus()).isEqualTo(
                org.springframework.http.HttpStatus.BAD_REQUEST.value()
            );
            assertThat(
                mapper.readTree(response.getContentAsByteArray()).path("code").asText()
            ).isEqualTo("VALIDATION_ERROR");
        }
        verifyNoInteractions(ownership, resolver);
    }

    @Test
    void validRequestReachesApplicationWithTypedPeriodAndPurpose() throws Exception {
        var actor = new DashboardActor(UUID.randomUUID(), UUID.randomUUID());
        when(ownership.resolveReadOnly("auth")).thenReturn(actor);
        when(
            resolver.resolve(
                org.mockito.ArgumentMatchers.eq(actor),
                org.mockito.ArgumentMatchers.eq("auth"),
                org.mockito.ArgumentMatchers.any()
            )
        ).thenReturn(new DashboardDataChoices.Resolution(1, "snapshot", List.of(), List.of()));
        var response = mvc
            .perform(
                post("/dashboards/composition/capabilities")
                    .header("Authorization", "auth")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"deviceIds\":[\"00000000-0000-0000-0000-000000000001\"],\"period\":\"LAST_7_DAYS\",\"purpose\":\"HISTORY\"}"
                    )
            )
            .andReturn()
            .getResponse();
        assertThat(response.getStatus()).isEqualTo(org.springframework.http.HttpStatus.OK.value());
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        var captured = ArgumentCaptor.forClass(DashboardCapabilityResolution.Request.class);
        verify(resolver).resolve(
            org.mockito.ArgumentMatchers.eq(actor),
            org.mockito.ArgumentMatchers.eq("auth"),
            captured.capture()
        );
        assertThat(captured.getValue().period()).isEqualTo(CapabilityPeriod.LAST_7_DAYS);
        assertThat(captured.getValue().purpose()).isEqualTo(CapabilityPurpose.HISTORY);
    }

    @ParameterizedTest
    @CsvSource({
        "REGISTERED_NUMERIC_METRIC,REGISTERED_NUMERIC_METRIC",
        "RECORDED_VEHICLE_FIELD,RECORDED_VEHICLE_FIELD",
        "DOMAIN_EVIDENCE,DOMAIN_EVIDENCE",
    })
    void selectableFamilyWireNamesProjectExplicitlyToDescriptorKinds(
        String wire,
        WidgetDataKind expected
    ) throws Exception {
        var choice = mapper.readValue(
            choiceWithFamily("\"" + wire + "\""),
            DashboardDataChoices.Choice.class
        );
        assertThat(choice.family().widgetKind()).isEqualTo(expected);
        assertThat(mapper.valueToTree(choice).path("family").asText()).isEqualTo(wire);
    }

    @Test
    void operatorTextIsAValidDescriptorButNeverASelectableDataFamily() throws Exception {
        var descriptor = mapper.readValue(
            "{\"dataKind\":\"OPERATOR_TEXT\"}",
            WidgetCapabilities.Descriptor.class
        );
        assertThat(descriptor.dataKind()).isEqualTo(WidgetDataKind.OPERATOR_TEXT);
        assertThatThrownBy(() ->
            mapper.readValue(
                choiceWithFamily("\"OPERATOR_TEXT\""),
                DashboardDataChoices.Choice.class
            )
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        assertThat(DashboardDataFamily.values()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "null", "\"0\"", "\"UNKNOWN\"" })
    void malformedOwnerMetadataCannotBecomeTypedCapabilities(String value) {
        assertThatThrownBy(() ->
            mapper.readValue(choiceWithFamily(value), DashboardDataChoices.Choice.class)
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        assertThatThrownBy(() ->
            mapper.readValue("{\"dataKind\":" + value + "}", WidgetCapabilities.Descriptor.class)
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        for (String field : List.of("purpose", "readiness")) {
            String counterpart = field.equals("purpose")
                ? "\"readiness\":\"COMPATIBLE\""
                : "\"purpose\":\"CURRENT\"";
            assertThatThrownBy(() ->
                mapper.readValue(
                    "{\"" + field + "\":" + value + "," + counterpart + "}",
                    DashboardDataChoices.View.class
                )
            ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        }
    }
}
