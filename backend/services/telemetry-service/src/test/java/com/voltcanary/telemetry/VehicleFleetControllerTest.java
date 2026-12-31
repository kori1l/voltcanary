package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.VehiclePositionTargets;
import com.voltcanary.telemetry.adapter.PositionSourceAccess;
import com.voltcanary.telemetry.controller.VehicleFleetController;
import com.voltcanary.telemetry.domain.TelemetryFailure;
import com.voltcanary.telemetry.service.DashboardScopes;
import com.voltcanary.telemetry.service.FleetPositionReads;
import com.voltcanary.telemetry.service.PositionReads;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VehicleFleetControllerTest {

    @Test
    void authorizesWholeBatchBeforeReadingAndRejectsOversizedInput() {
        var reads = mock(PositionReads.class);
        var sources = mock(PositionSourceAccess.class);
        var controller = new VehicleFleetController(
            new FleetPositionReads(mock(DashboardScopes.class), sources, reads)
        );
        var targets = List.of(new VehiclePositionTargets.Target(UUID.randomUUID(), "gps"));
        doThrow(
            new ApplicationFailure(TelemetryFailure.FLEET_BINDING_DENIED, "Fleet access denied")
        )
            .when(sources)
            .requireFleet("user", targets);
        assertThatThrownBy(() ->
            controller.latest(new VehicleFleetController.Request(targets, null), "user", null)
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(TelemetryFailure.FLEET_BINDING_DENIED)
        );
        verifyNoInteractions(reads);
        assertThatThrownBy(() ->
            controller.latest(
                new VehicleFleetController.Request(
                    Collections.nCopies(101, targets.getFirst()),
                    null
                ),
                "user",
                null
            )
        ).isInstanceOfSatisfying(ApplicationFailure.class, failure ->
            assertThat(failure.code()).isEqualTo(TelemetryFailure.FLEET_TARGETS_INVALID)
        );
    }
}
