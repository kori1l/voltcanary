package com.voltcanary.telemetry.service;

import com.voltcanary.common.web.CommercialClient;
import java.sql.Timestamp;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TrialRetention {

    private final CommercialClient authority;
    private final JdbcTemplate jdbc;

    @Scheduled(
        initialDelayString = "${app.commercial.retention-ms:3600000}",
        fixedDelayString = "${app.commercial.retention-ms:3600000}"
    )
    public void expire() {
        for (var scope : authority.retention()) {
            var before = Timestamp.from(scope.before());
            jdbc.update(
                "delete from telemetry.measurements where account_id=? and device_id=? and recorded_at<?",
                scope.account(),
                scope.device(),
                before
            );
            jdbc.update(
                "delete from telemetry.positions where device_id=? and recorded_at<?",
                scope.device(),
                before
            );
        }
    }
}
