package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.application.DashboardCapabilityResolution;
import com.voltcanary.dashboard.application.DefinitionBindings;
import com.voltcanary.dashboard.application.DefinitionValidation;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.port.DashboardEvidenceReads;
import com.voltcanary.dashboard.port.DashboardOwnership;
import com.voltcanary.dashboard.port.TemplateDeviceCatalogue;
import com.voltcanary.dashboard.query.WidgetManifests;
import com.voltcanary.dashboard.query.WidgetQueryDecoder;
import com.voltcanary.dashboard.templates.CompositionPanelCompiler;
import com.voltcanary.dashboard.templates.DashboardCompositionPreparation;
import com.voltcanary.dashboard.templates.DashboardTemplateAssembler;
import com.voltcanary.dashboard.templates.TemplateDefinitionChecks;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Owner half of the recorded composition contract that the assistant's outcome verifier relies on. The
 * preparation, definition checks and digest are real; device reads are the recorded catalogue. A failure
 * here means the assistant would compare against another definition shape, so record it for both services.
 */
class CompositionContractTest {

    private static final String CONTRACT = "/contracts/dashboard-composition.json";
    private static final String OWNER = "Bearer owner";

    private final ObjectMapper mapper = new ObjectMapper();

    @TestFactory
    List<DynamicTest> realPreparationReturnsTheRecordedResponses() throws IOException {
        JsonNode contract;
        try (var input = getClass().getResourceAsStream(CONTRACT)) {
            contract = mapper.readTree(input);
        }
        var service = service(contract.path("devices"));
        var actor = new DashboardActor(new UUID(0, 1), new UUID(0, 2));
        return StreamSupport.stream(contract.path("cases").spliterator(), false)
            .map(recorded ->
                DynamicTest.dynamicTest(recorded.path("name").asText(), () -> {
                    var prepared = service.prepare(
                        actor,
                        OWNER,
                        mapper.treeToValue(
                            recorded.path("request"),
                            DashboardCompositionPreparation.Request.class
                        )
                    );
                    // Read back from text, because number node types differ before serialization.
                    assertThat(mapper.readTree(mapper.writeValueAsString(prepared))).isEqualTo(
                        recorded.path("response")
                    );
                })
            )
            .toList();
    }

    private DashboardCompositionPreparation service(JsonNode devices) throws IOException {
        var ownership = mock(DashboardOwnership.class);
        when(ownership.readableDevices(eq(OWNER), any(), any())).thenAnswer(call ->
            call.getArgument(1)
        );
        var catalogue = mock(TemplateDeviceCatalogue.class);
        for (var item : devices) {
            var device = mapper.treeToValue(item, TemplateDeviceCatalogue.Device.class);
            when(catalogue.read(eq(OWNER), eq(device.id()))).thenReturn(device);
        }
        var manifests = new WidgetManifests();
        // Data identities are resolved from live evidence and have their own tests.
        var capabilities = mock(DashboardCapabilityResolution.class);
        return new DashboardCompositionPreparation(
            ownership,
            catalogue,
            new TemplateDefinitionChecks(
                new DefinitionValidation(mapper),
                new DefinitionBindings(ownership, mapper, mock(DashboardEvidenceReads.class)),
                manifests,
                new WidgetQueryDecoder(mapper)
            ),
            new DashboardTemplateAssembler(mapper),
            mapper,
            capabilities,
            new CompositionPanelCompiler(manifests, capabilities, mapper)
        );
    }
}
