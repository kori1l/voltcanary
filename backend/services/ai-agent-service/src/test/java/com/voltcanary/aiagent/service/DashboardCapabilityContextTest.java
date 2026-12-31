package com.voltcanary.aiagent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext.ResourceRef;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class DashboardCapabilityContextTest {

    @ParameterizedTest
    @ValueSource(strings = { "0", "true", "null", "\"0\"", "\"UNKNOWN\"", "\"OPERATOR_TEXT\"" })
    void rejectsMalformedOrDescriptorOnlyFamilyAtTheOwnerReadBoundary(String family) {
        var fixture = new Fixture(
            "{\"snapshotId\":\"snapshot\",\"choices\":[{\"choiceId\":\"choice\",\"deviceId\":\"DEVICE\",\"family\":" +
                family +
                "}]}"
        );
        var failure = assertThrows(ApplicationFailure.class, () ->
            fixture.loader.enrich(
                fixture.context,
                fixture.refs,
                List.of(fixture.device),
                Map.of(fixture.device.toString(), "device-ref"),
                Map.of(),
                "Bearer test"
            )
        );
        assertEquals(FailureKind.UNAVAILABLE, failure.kind());
        fixture.server.verify();
    }

    @Test
    void preservesMissingAndStaleEvidenceInTheModelContext() {
        var fixture = new Fixture(
            """
            {"snapshotId":"snapshot","choices":[
              {"choiceId":"missing","deviceId":"DEVICE","sourceId":"SOURCE","key":"doors",
               "family":"RECORDED_VEHICLE_FIELD","currentStatus":"MISSING","sourceFreshness":"NO_DATA","historyStatus":"UNKNOWN"},
              {"choiceId":"stale","deviceId":"DEVICE","sourceId":"SOURCE","key":"speed",
               "family":"RECORDED_VEHICLE_FIELD","currentStatus":"OBSERVED","sourceFreshness":"STALE","historyStatus":"UNKNOWN"}
            ]}
            """
        );
        fixture.loader.enrich(
            fixture.context,
            fixture.refs,
            List.of(fixture.device),
            Map.of(fixture.device.toString(), "device-ref"),
            Map.of("sourceId", fixture.source),
            "Bearer test"
        );

        var choices = (List<?>) fixture.context.get("dashboardDataChoices");
        var missing = (Map<?, ?>) choices.get(0);
        var stale = (Map<?, ?>) choices.get(1);
        assertEquals("MISSING", missing.get("currentStatus"));
        assertEquals("NO_DATA", missing.get("sourceFreshness"));
        assertEquals("UNKNOWN", missing.get("historyStatus"));
        assertEquals("OBSERVED", stale.get("currentStatus"));
        assertEquals("STALE", stale.get("sourceFreshness"));
        assertEquals("UNKNOWN", stale.get("historyStatus"));
        fixture.server.verify();
    }

    @Test
    void newlyConnectedSourceWithoutFieldsRemainsSelected() {
        var fixture = new Fixture();
        fixture.loader.enrich(
            fixture.context,
            fixture.refs,
            List.of(fixture.device),
            Map.of(fixture.device.toString(), "device-ref"),
            Map.of("sourceId", fixture.source),
            "Bearer test"
        );

        assertEquals("source-ref", fixture.context.get("selectedDashboardSourceRef"));
        assertEquals(List.of(), fixture.context.get("dashboardDataChoices"));
        fixture.server.verify();
    }

    @Test
    void sourceOwnedByAnotherDeviceIsRejectedEvenWithNoFields() {
        var fixture = new Fixture();
        UUID otherDevice = UUID.randomUUID();
        var rejected = assertThrows(ApplicationFailure.class, () ->
            fixture.loader.enrich(
                fixture.context,
                fixture.refs,
                List.of(otherDevice),
                Map.of(otherDevice.toString(), "other-device"),
                Map.of("sourceId", fixture.source),
                "Bearer test"
            )
        );

        assertEquals(FailureKind.NOT_FOUND, rejected.kind());
        fixture.server.verify();
    }

    private static final class Fixture {

        final UUID device = UUID.randomUUID();
        final String source = UUID.randomUUID().toString();
        final Map<String, Object> context = new LinkedHashMap<>();
        final List<ResourceRef> refs = new ArrayList<>(
            List.of(
                new ResourceRef(
                    "source-ref",
                    PlanningResourceKind.SOURCE,
                    source,
                    Map.of("deviceId", device.toString())
                )
            )
        );
        final MockRestServiceServer server;
        final DashboardCapabilityContext loader;

        Fixture() {
            this("{\"snapshotId\":\"snapshot\",\"choices\":[]}");
        }

        Fixture(String response) {
            var builder = JacksonRestClients.builder().baseUrl("http://dashboard.test");
            server = MockRestServiceServer.bindTo(builder).build();
            server
                .expect(requestTo("http://dashboard.test/dashboards/composition/capabilities"))
                .andRespond(
                    withSuccess(
                        response.replace("DEVICE", device.toString()).replace("SOURCE", source),
                        MediaType.APPLICATION_JSON
                    )
                );
            loader = new DashboardCapabilityContext(builder.build());
        }
    }
}
