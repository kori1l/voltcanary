package com.voltcanary.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.simulator.dto.ValidationError;
import com.voltcanary.simulator.yaml.SimulationYamlParser;
import com.voltcanary.simulator.yaml.VehicleGpsYamlValidation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class VehicleGpsYamlValidationTest {

    @Test
    void anAcceptedRouteHasNoErrors() throws Exception {
        assertThat(
            paths(
                """
                {"gps": {"routeId": "CITY_LOOP", "speedKmh": 40, "vehicleMetrics": false,
                   "waypoints": [{"latitude": 44.8, "longitude": 20.4, "stopSeconds": 5},
                                 {"latitude": 44.9, "longitude": 20.5}]},
                 "simulator": {"mode": "NORMAL", "protocol": "HTTP"},
                 "schedule": {"interval": "5s", "duration": "30m"},
                 "metrics": {"latitude": {"type": "generated"}, "longitude": {"type": "generated"},
                   "speedKmh": {"type": "generated"}, "headingDeg": {"type": "generated"}}}
                """
            )
        ).isEmpty();
    }

    @Test
    void everyBrokenPartIsReportedInTheOrderOfTheDocument() throws Exception {
        assertThat(
            paths(
                """
                {"gps": {"routeId": "OTHER", "speedKmh": 500, "extra": 1, "vehicleMetrics": "yes",
                   "initialFuelPercent": 101, "fuelTankLitres": 0,
                   "waypoints": [{"latitude": 91, "longitude": 181, "stopSeconds": 1.5, "x": 1}]},
                 "simulator": {"mode": "DEMO", "protocol": "MQTT"},
                 "schedule": {"speed": 2, "interval": "60s", "duration": "1s", "startDelay": "1s"},
                 "anomalies": [1],
                 "metrics": {}}
                """
            ).subList(0, 20)
        ).containsExactly(
            "gps.extra",
            "gps.vehicleMetrics",
            "gps.initialFuelPercent",
            "gps.fuelTankLitres",
            "gps.waypoints",
            "gps.waypoints",
            "gps.waypoints.latitude",
            "gps.waypoints.longitude",
            "gps.waypoints.stopSeconds",
            "gps.waypoints",
            "gps.routeId",
            "gps.speedKmh",
            "simulator.mode",
            "simulator.protocol",
            "schedule.speed",
            "schedule.interval",
            "schedule.duration",
            "schedule.startDelay",
            "anomalies",
            "metrics"
        );
    }

    @Test
    void anUnreadableDurationIsOneScheduleError() throws Exception {
        assertThat(paths("{\"schedule\": {\"interval\": \"soon\"}}")).contains("schedule");
    }

    private static List<String> paths(String json) throws Exception {
        List<ValidationError> errors = new ArrayList<>();
        VehicleGpsYamlValidation.validate(
            new ObjectMapper().readTree(json),
            new SimulationYamlParser(),
            errors
        );
        return errors.stream().map(ValidationError::path).toList();
    }
}
