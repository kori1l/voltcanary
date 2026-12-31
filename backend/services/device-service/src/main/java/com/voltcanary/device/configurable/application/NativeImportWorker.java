package com.voltcanary.device.configurable.application;

import com.voltcanary.device.configurable.port.NativeImportQueue;
import com.voltcanary.device.configurable.port.NativeImportQueue.Pending;
import com.voltcanary.device.configurable.port.NativeImports;
import com.voltcanary.vcl.VclException;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Only persisted, explicitly confirmed imports are eligible; every advance renews owner authority. */
@Component
@ConditionalOnProperty(
    name = "app.native-data.import-worker-enabled",
    havingValue = "true",
    matchIfMissing = true
)
@RequiredArgsConstructor
@Slf4j
public class NativeImportWorker {

    private final NativeImportQueue queue;
    private final NativeImports imports;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.native-data.import-worker-delay-ms:1000}")
    public void advanceConfirmedImports() {
        List<Pending> pending;
        try {
            pending = queue.pending(clock.instant());
        } catch (RuntimeException unavailable) {
            log.warn(
                "nativeImportWorker outcome=OWNER_STORE_UNAVAILABLE reason={}",
                unavailable.getClass().getSimpleName()
            );
            return;
        }
        for (var job : pending) {
            try {
                imports.advance(job.account(), job.actor(), job.id(), job.revision());
            } catch (VclException held) {
                defer(job, held.code());
            } catch (RuntimeException unavailable) {
                log.warn(
                    "nativeImportWorker jobId={} reason={}",
                    job.id(),
                    unavailable.getClass().getSimpleName()
                );
                defer(job, "OWNER_STORE_UNAVAILABLE");
            }
        }
    }

    private void defer(Pending job, String code) {
        log.warn("nativeImportWorker jobId={} outcome={}", job.id(), code);
        try {
            queue.defer(job, clock.instant().plusSeconds(15));
        } catch (RuntimeException unavailable) {
            log.warn(
                "nativeImportWorker jobId={} outcome=RETRY_SCHEDULE_UNAVAILABLE reason={}",
                job.id(),
                unavailable.getClass().getSimpleName()
            );
        }
    }
}
