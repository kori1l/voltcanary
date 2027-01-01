package com.voltcanary.simulator.generator;

import com.voltcanary.simulator.domain.SimulationProfile;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SimulationGeneratorSelection {

    private final GenericApplianceGenerator appliance;
    private final VehicleGpsGenerator vehicle;

    public TelemetryGenerator forProfile(SimulationProfile profile) {
        return profile == SimulationProfile.VEHICLE_GPS ? vehicle : appliance;
    }

    public void release(UUID runId) {
        appliance.release(runId);
        vehicle.release(runId);
    }
}
