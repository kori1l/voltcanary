package com.voltcanary.device.commercial;

import com.voltcanary.common.web.Commercial.DemoState;
import com.voltcanary.device.service.DeviceDeletionService;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owns the expiry of simulator-only devices. A physical source makes the device permanent. */
@Service
@RequiredArgsConstructor
public class TemporaryDemos {

    private final Agreements agreements;
    private final DeviceDeletionService deletions;
    private final DemoDeviceRepository demos;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DemoState state(UUID account, UUID device) {
        return demos.state(account, device);
    }

    @Transactional
    @Scheduled(
        initialDelayString = "${app.commercial.cleanup-ms:60000}",
        fixedDelayString = "${app.commercial.cleanup-ms:60000}"
    )
    public void sweep() {
        agreements.lock();
        for (var demo : demos.expired(clock.instant())) {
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
