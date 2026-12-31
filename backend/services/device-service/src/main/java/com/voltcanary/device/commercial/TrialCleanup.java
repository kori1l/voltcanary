package com.voltcanary.device.commercial;

import com.voltcanary.device.commercial.DemoDeviceRepository.TrialDemo;
import com.voltcanary.device.service.DeviceDeletionService;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TrialCleanup {

    private final Agreements agreements;
    private final DeviceDeletionService deletions;
    private final DemoDeviceRepository demos;
    private final Clock clock;

    @Transactional
    public java.util.List<com.voltcanary.common.web.Commercial.Retention> retention() {
        var now = clock.instant();
        var candidates = demos.simulatedDuringTrial(now);
        var result = new java.util.ArrayList<com.voltcanary.common.web.Commercial.Retention>();
        var allocations = agreements.at(accounts(candidates), now);
        for (var demo : candidates) {
            var current = allocations.get(demo.account());
            if (current != null && current.revision().equals(demo.revision())) {
                var meter = com.voltcanary.common.web.Commercial.Meter.RETENTION_DAYS;
                var days = Math.min(current.limits().get(meter), policy.getGlobal().get(meter));
                result.add(
                    new com.voltcanary.common.web.Commercial.Retention(
                        demo.account(),
                        demo.device(),
                        now.minus(java.time.Duration.ofDays(days))
                    )
                );
            }
        }
        return result;
    }

    private final CommercialPolicy policy;

    private static Set<UUID> accounts(List<TrialDemo> demos) {
        return demos.stream().map(TrialDemo::account).collect(Collectors.toSet());
    }

    @Transactional
    @Scheduled(
        initialDelayString = "${app.commercial.cleanup-ms:60000}",
        fixedDelayString = "${app.commercial.cleanup-ms:60000}"
    )
    public void sweep() {
        agreements.lock();
        var now = clock.instant();
        var expired = demos.afterTrial(now);
        // The usage guard is held, so the allocations stay the same during the sweep.
        var allocations = agreements.at(accounts(expired), now);
        for (var demo : expired) {
            var current = allocations.get(demo.account());
            if (
                current == null ||
                !current.revision().equals(demo.revision()) ||
                now.isBefore(current.until())
            ) continue;
            if (deletions.retireDemo(demo.account(), demo.device(), Agreements.SYSTEM)) {
                agreements.audit(
                    Agreements.SYSTEM,
                    Agreements.Change.DEMO_REMOVED,
                    demo.device(),
                    null
                );
            }
        }
    }
}
