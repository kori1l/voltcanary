package com.voltcanary.telemetry.variable;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.telemetry.config.VariableProcessingProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

@Component
public class ProcessingReconciliation {

    public record Entry(long cursor, SourceProcessingConfigEvent bundle) {}

    private static final long RECONCILE_INTERVAL_MILLIS = 15_000L;
    private static final long INITIAL_RECONCILE_DELAY_MILLIS = 5_000L;
    private static final int BUNDLE_PAGE_ROWS = 100;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

    private final ProcessingBundles bundles;
    private final VariableProcessingProperties properties;
    private final ProcessingCursorStore cursor;
    private final TransactionTemplate transaction;
    private final RestClient client;

    public ProcessingReconciliation(
        ProcessingBundles bundles,
        VariableProcessingProperties properties,
        ProcessingCursorStore cursor,
        TransactionTemplate transaction,
        RestClient.Builder builder
    ) {
        this.bundles = bundles;
        this.properties = properties;
        this.cursor = cursor;
        this.transaction = transaction;
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build()
        );
        factory.setReadTimeout(READ_TIMEOUT);
        client = builder
            .baseUrl(properties.getDeviceServiceBaseUrl())
            .requestFactory(factory)
            .build();
    }

    @Scheduled(
        fixedDelay = RECONCILE_INTERVAL_MILLIS,
        initialDelay = INITIAL_RECONCILE_DELAY_MILLIS
    )
    public void reconcile() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            long after = cursor.current();
            Entry[] page = page(after);
            if (page == null || page.length == 0) {
                return;
            }
            transaction.executeWithoutResult(status -> apply(after, page));
        } catch (RuntimeException failure) {
            LoggerFactory.getLogger(getClass()).warn(
                "Processing reconciliation unavailable cause={}",
                failure.getClass().getSimpleName()
            );
        }
    }

    /** Runs without a transaction: a slow device service must not hold a connection or a lock. */
    private Entry[] page(long after) {
        return client
            .get()
            .uri(
                "/internal/source-processing-bundles?after={after}&limit={limit}",
                after,
                BUNDLE_PAGE_ROWS
            )
            .header("X-Internal-Service-Token", properties.getInternalServiceToken())
            .retrieve()
            .body(Entry[].class);
    }

    private void apply(long after, Entry[] page) {
        // Another worker applied this page while it was being read. The next run continues there.
        if (cursor.lock() != after) {
            return;
        }
        for (Entry entry : page) {
            bundles.apply(entry.bundle());
        }
        cursor.move(page[page.length - 1].cursor());
    }
}
