package com.voltcanary.telemetry.service;

import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.telemetry.repository.PositionRepository;
import com.voltcanary.telemetry.repository.TelemetryMeasurementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TrialRetention {

    private final CommercialClient authority;
    private final TelemetryMeasurementRepository measurements;
    private final PositionRepository positions;

    @Scheduled(
        initialDelayString = "${app.commercial.retention-ms:3600000}",
        fixedDelayString = "${app.commercial.retention-ms:3600000}"
    )
    public void expire() {
        for (var scope : authority.retention()) {
            measurements.deleteBefore(scope.account(), scope.device(), scope.before());
            positions.deleteBefore(scope.device(), scope.before());
        }
    }
}
