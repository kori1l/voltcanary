package com.voltcanary.ingestion.connector;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.ingestion.adapter.api.AdapterCapabilities;
import com.voltcanary.ingestion.adapter.api.AdapterCapability;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.AdapterManifest;
import com.voltcanary.ingestion.adapter.api.IngestionAdapterResolver;
import com.voltcanary.ingestion.adapter.api.PollingTelemetryAdapter;
import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;
import com.voltcanary.ingestion.adapter.api.SubscriptionTelemetryAdapter;
import com.voltcanary.ingestion.adapter.api.SubscriptionTelemetrySink;
import com.voltcanary.ingestion.adapter.api.TelemetryAdapter;
import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.IngestionContext;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TelemetryOrigin;
import com.voltcanary.ingestion.canonical.TransportType;
import com.voltcanary.ingestion.pipeline.IngestionResult;
import com.voltcanary.ingestion.pipeline.TelemetryIngestionPipeline;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConnectorSupervisorTest {

    private final ConnectorRuntimeProperties properties = properties();
    private final ConnectorScheduler scheduler = new ConnectorScheduler(properties);
    private final ConnectorBackoffPolicy backoffPolicy = new ConnectorBackoffPolicy(properties);
    private final ConnectorHealthManager healthManager = new ConnectorHealthManager();
    private final RecordingPipeline pipeline = new RecordingPipeline();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

    @Test
    void blockedPollDoesNotDelayOtherSourcesOrItsOwnLeaseHeartbeat() throws Exception {
        var blocked = config(1L, "ACTIVE", Map.of("pollInterval", "1m"));
        var healthy = config(1L, "ACTIVE", Map.of("pollInterval", "1m"));
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var healthyPolled = new java.util.concurrent.CountDownLatch(1);
        var heartbeatFinished = new java.util.concurrent.LinkedBlockingQueue<Instant>();
        var leases = new InMemoryConnectorLeaseManager(properties, clock);
        PollingTelemetryAdapter adapter = new PollingTelemetryAdapter() {
            public AdapterManifest manifest() {
                return ConnectorSupervisorTest.manifest(AdapterCapability.POLLING);
            }

            public List<IncomingTelemetryMessage> poll(SourceRuntimeConfig source) {
                if (source.dataSourceId().equals(blocked.dataSourceId())) {
                    started.countDown();
                    try {
                        if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Test did not release blocked poll");
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return List.of();
                    }
                } else {
                    healthyPolled.countDown();
                }
                return List.of();
            }
        };
        properties.setWorkConcurrency(2);
        var tasks = new BoundedConnectorTasks(properties);
        var supervisor = supervisor(
            leases,
            adapter,
            new ConnectorTaskDispatcher() {
                public boolean heartbeat(Runnable task) {
                    return tasks.heartbeat(() -> {
                        try {
                            task.run();
                        } finally {
                            heartbeatFinished.add(clock.instant());
                        }
                    });
                }

                public boolean work(Runnable task) {
                    return tasks.work(task);
                }
            }
        );
        try {
            supervisor.reconcile(List.of(blocked, healthy));
            supervisor.tick();
            assertThat(started.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(healthyPolled.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            for (int worker = 0; worker < 2; worker++) {
                assertThat(
                    heartbeatFinished.poll(2, java.util.concurrent.TimeUnit.SECONDS)
                ).isNotNull();
            }
            for (int i = 0; i < 7; i++) {
                clock.advance(Duration.ofSeconds(5));
                supervisor.tick();
                for (int worker = 0; worker < 2; worker++) {
                    assertThat(
                        heartbeatFinished.poll(2, java.util.concurrent.TimeUnit.SECONDS)
                    ).isEqualTo(clock.instant());
                }
                assertThat(
                    leases.isCurrent(leases.current(blocked.dataSourceId()).orElseThrow())
                ).isTrue();
            }
        } finally {
            supervisor.reconcile(List.of());
            release.countDown();
            tasks.close();
        }
    }

    @Test
    void supersededSubscriptionCallbackCannotForwardIntoReplacementWorker() {
        var source = config(1L, "ACTIVE", Map.of());
        var adapter = new RecordingSubscriptionAdapter();
        var supervisor = supervisor(new ManualLeaseManager(), adapter);
        supervisor.reconcile(List.of(source));
        supervisor.tick();
        var staleSink = adapter.sink;
        supervisor.reconcile(List.of());
        supervisor.reconcile(List.of(source));
        supervisor.tick();
        staleSink.accept(message(source));
        staleSink.reject(source, new IllegalStateException("Late failure from previous session"));
        assertThat(pipeline.ingested).isEmpty();
        assertThat(adapter.stops).isEqualTo(1);
        assertThat(supervisor.state(source.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.RUNNING
        );
        adapter.sink.accept(message(source));
        assertThat(pipeline.ingested).hasSize(1);
    }

    @Test
    void replacementWaitsForPendingSubscriptionSetupAndCleanup() throws Exception {
        var source = config(1L, "ACTIVE", Map.of());
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var starts = new java.util.concurrent.atomic.AtomicInteger();
        var queued = new java.util.concurrent.ConcurrentLinkedQueue<Runnable>();
        var adapter = new SubscriptionTelemetryAdapter() {
            public AdapterManifest manifest() {
                return ConnectorSupervisorTest.manifest(AdapterCapability.SUBSCRIPTION);
            }

            public void startSubscription(
                SourceRuntimeConfig config,
                SubscriptionTelemetrySink sink
            ) {
                if (starts.incrementAndGet() == 1) {
                    started.countDown();
                    try {
                        if (
                            !release.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        ) throw new IllegalStateException("Setup was not released");
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                }
            }

            public void stopSubscription(SourceRuntimeConfig config) {}
        };
        var supervisor = supervisor(
            new InMemoryConnectorLeaseManager(properties, clock),
            adapter,
            new ConnectorTaskDispatcher() {
                public boolean heartbeat(Runnable task) {
                    task.run();
                    return true;
                }

                public boolean work(Runnable task) {
                    return queued.add(task);
                }
            }
        );
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            supervisor.reconcile(List.of(source));
            supervisor.tick();
            var setup = executor.submit(queued.remove());
            try {
                assertThat(started.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                supervisor.reconcile(List.of());
                supervisor.reconcile(List.of(source));
                supervisor.tick();
                assertThat(queued).isEmpty();
                assertThat(starts).hasValue(1);
            } finally {
                release.countDown();
            }
            setup.get(2, java.util.concurrent.TimeUnit.SECONDS);
            supervisor.tick();
            queued.remove().run();
            assertThat(starts).hasValue(2);
            assertThat(supervisor.state(source.dataSourceId())).isEqualTo(
                ConnectorRuntimeState.RUNNING
            );
            supervisor.reconcile(List.of());
        }
    }

    @Test
    void renewsQuietSubscriptionBetweenPollingDeadlinesAndClosesItWhenOwnershipIsLost() {
        properties.setLeaseTtl(Duration.ofSeconds(30));
        var config = config(1L, "ACTIVE", Map.of("pollInterval", "1m"));
        var adapter = new RecordingSubscriptionAdapter();
        var leases = new InMemoryConnectorLeaseManager(properties, clock);
        var supervisor = supervisor(leases, adapter);
        supervisor.reconcile(List.of(config));
        supervisor.tick();
        for (int i = 0; i < 7; i++) {
            clock.advance(Duration.ofSeconds(5));
            supervisor.tick();
            assertThat(leases.current(config.dataSourceId())).isPresent();
        }
        assertThat(adapter.starts).isEqualTo(1);
        assertThat(adapter.stops).isZero();
        leases.release(leases.current(config.dataSourceId()).orElseThrow());
        supervisor.tick();
        assertThat(adapter.stops).isEqualTo(1);
        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.LEASE_LOST
        );
    }

    @Test
    void pollingSourceRunsOnlyWhenLeaseIsOwned() {
        SourceRuntimeConfig config = config(1L, "ACTIVE", Map.of("pollInterval", "1s"));
        RecordingPollingAdapter adapter = new RecordingPollingAdapter(message(config));
        ManualLeaseManager leaseManager = new ManualLeaseManager();
        ConnectorSupervisor supervisor = supervisor(leaseManager, adapter);

        leaseManager.allowAcquire = true;
        supervisor.reconcile(List.of(config));
        supervisor.tick();

        assertThat(adapter.polls).isEqualTo(1);
        assertThat(pipeline.ingested).hasSize(1);
        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.RUNNING
        );

        clock.advance(Duration.ofSeconds(1));
        leaseManager.allowRenew = false;
        supervisor.tick();

        assertThat(adapter.polls).isEqualTo(1);
        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.LEASE_LOST
        );
        assertThat(healthManager.snapshot(config.sourceId()).lastReceiptAt()).isEqualTo(
            message(config).receivedAt()
        );
        assertThat(healthManager.snapshot(config.sourceId()).lastReceiptClock()).isEqualTo(
            message(config).origin().clock()
        );
        assertThat(healthManager.snapshot(config.sourceId()).state()).isEqualTo(
            ConnectorRuntimeState.LEASE_LOST
        );
    }

    @Test
    void configVersionChangeRestartsSubscriptionAndDisabledSourceStopsIt() {
        SourceRuntimeConfig first = config(1L, "ACTIVE", Map.of());
        SourceRuntimeConfig second = new SourceRuntimeConfig(
            first.sourceId(),
            first.dataSourceId(),
            first.accountId(),
            first.deviceId(),
            first.adapterType(),
            first.protocol(),
            first.transport(),
            SourceStatus.ACTIVE,
            first.mappingSchemaVersion(),
            first.adapterConfigSchemaVersion(),
            first.mapping(),
            Map.of("pollInterval", "2s"),
            first.credentialReferences(),
            first.homeRegion(),
            2L
        );
        RecordingSubscriptionAdapter adapter = new RecordingSubscriptionAdapter();
        ConnectorSupervisor supervisor = supervisor(new ManualLeaseManager(), adapter);

        supervisor.reconcile(List.of(first));
        supervisor.tick();
        supervisor.reconcile(List.of(second));
        supervisor.tick();
        supervisor.reconcile(List.of());

        assertThat(adapter.starts).isEqualTo(2);
        assertThat(adapter.stops).isEqualTo(2);
        assertThat(supervisor.state(first.dataSourceId())).isEqualTo(ConnectorRuntimeState.STOPPED);
    }

    @Test
    void failedSourceBacksOffWithoutStoppingOtherSources() {
        SourceRuntimeConfig failing = config(1L, "ACTIVE", Map.of("pollInterval", "1s"));
        SourceRuntimeConfig healthy = new SourceRuntimeConfig(
            "healthy-source",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_HTTP_POLLING,
            ProtocolType.HTTP,
            TransportType.HTTP,
            SourceStatus.ACTIVE,
            "mapping.v1",
            "adapter.v1",
            Map.of(),
            Map.of("pollInterval", "1s"),
            Map.of(),
            "default",
            1L
        );
        SelectivePollingAdapter adapter = new SelectivePollingAdapter(
            failing.sourceId(),
            message(healthy)
        );
        ConnectorSupervisor supervisor = supervisor(new ManualLeaseManager(), adapter);

        supervisor.reconcile(List.of(failing, healthy));
        supervisor.tick();

        assertThat(supervisor.state(failing.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.DEGRADED
        );
        assertThat(supervisor.state(healthy.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.RUNNING
        );
        assertThat(pipeline.ingested).hasSize(1);
        assertThat(healthManager.snapshot(failing.sourceId()).nextAttemptAt()).isAfter(
            clock.instant()
        );
    }

    @Test
    void modbusPollingFailureUsesConnectorHealthAndBackoff() {
        SourceRuntimeConfig config = new SourceRuntimeConfig(
            "modbus-source",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_MODBUS_TCP,
            ProtocolType.MODBUS_TCP,
            TransportType.TCP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            Map.of("registers", List.of(Map.of("metric", "voltageV", "address", 0))),
            Map.of("host", "plc-1.internal", "pollInterval", "1s"),
            Map.of(),
            "default",
            1L
        );
        FailingPollingAdapter adapter = new FailingPollingAdapter(
            manifest(
                AdapterType.GENERIC_MODBUS_TCP,
                TransportType.TCP,
                ProtocolType.MODBUS_TCP,
                AdapterCapability.POLLING
            )
        );
        ConnectorSupervisor supervisor = supervisor(new ManualLeaseManager(), adapter);

        supervisor.reconcile(List.of(config));
        supervisor.tick();

        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.DEGRADED
        );
        assertThat(healthManager.snapshot(config.sourceId()).failureCode()).isEqualTo(
            AdapterFailure.Code.TIMEOUT
        );
        assertThat(healthManager.snapshot(config.sourceId()).nextAttemptAt()).isAfter(
            clock.instant()
        );
    }

    @Test
    void opcUaSubscriptionFailureStopsSessionAndBacksOffForReconnect() {
        SourceRuntimeConfig config = new SourceRuntimeConfig(
            "opcua-source",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_OPC_UA,
            ProtocolType.OPC_UA,
            TransportType.TCP,
            SourceStatus.ACTIVE,
            "v1",
            "v1",
            Map.of(
                "nodes",
                List.of(Map.of("metric", "voltageV", "nodeId", "ns=2;s=Line1.Voltage"))
            ),
            Map.of("endpointUrl", "opc.tcp://plc-1.internal:4840", "pollInterval", "1s"),
            Map.of(),
            "default",
            1L
        );
        RecordingSubscriptionAdapter adapter = new RecordingSubscriptionAdapter(
            manifest(
                AdapterType.GENERIC_OPC_UA,
                TransportType.TCP,
                ProtocolType.OPC_UA,
                AdapterCapability.SUBSCRIPTION
            )
        );
        ConnectorSupervisor supervisor = supervisor(new ManualLeaseManager(), adapter);

        supervisor.reconcile(List.of(config));
        supervisor.tick();
        adapter.sink.reject(
            config,
            new IllegalStateException("opc.tcp://host/?token=fixture-secret")
        );

        assertThat(adapter.starts).isEqualTo(1);
        assertThat(adapter.stops).isEqualTo(1);
        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.DEGRADED
        );
        var snapshot = healthManager.snapshot(config.sourceId());
        assertThat(snapshot.failureCode()).isEqualTo(AdapterFailure.Code.OPERATION_FAILED);
        assertThat(snapshot.toString()).doesNotContain("fixture-secret");

        clock.advance(Duration.ofSeconds(1));
        supervisor.tick();

        assertThat(adapter.starts).isEqualTo(2);
        assertThat(healthManager.snapshot(config.sourceId()).failureCode()).isNull();
    }

    @Test
    void staleSubscriptionOwnerCannotForwardAfterFailover() {
        SourceRuntimeConfig config = config(1L, "ACTIVE", Map.of("pollInterval", "1s"));
        RecordingSubscriptionAdapter adapter = new RecordingSubscriptionAdapter();
        ManualLeaseManager leaseManager = new ManualLeaseManager();
        ConnectorSupervisor supervisor = supervisor(leaseManager, adapter);

        supervisor.reconcile(List.of(config));
        supervisor.tick();
        ConnectorLease firstLease = leaseManager.current(config.dataSourceId()).orElseThrow();
        leaseManager.failOver(config.dataSourceId());

        adapter.sink.accept(message(config));

        assertThat(leaseManager.isCurrent(firstLease)).isFalse();
        assertThat(pipeline.ingested).isEmpty();
        assertThat(supervisor.state(config.dataSourceId())).isEqualTo(
            ConnectorRuntimeState.LEASE_LOST
        );
    }

    private ConnectorSupervisor supervisor(
        ConnectorLeaseManager leaseManager,
        TelemetryAdapter adapter
    ) {
        return supervisor(
            leaseManager,
            adapter,
            new ConnectorTaskDispatcher() {
                public boolean heartbeat(Runnable task) {
                    task.run();
                    return true;
                }

                public boolean work(Runnable task) {
                    task.run();
                    return true;
                }
            }
        );
    }

    private ConnectorSupervisor supervisor(
        ConnectorLeaseManager leaseManager,
        TelemetryAdapter adapter,
        ConnectorTaskDispatcher tasks
    ) {
        IngestionAdapterResolver resolver = ignored -> Optional.of(adapter);
        return new ConnectorSupervisor(
            leaseManager,
            resolver,
            scheduler,
            backoffPolicy,
            healthManager,
            pipeline,
            clock,
            tasks,
            org.mockito.Mockito.mock(com.voltcanary.common.web.CommercialClient.class)
        );
    }

    private static ConnectorRuntimeProperties properties() {
        ConnectorRuntimeProperties properties = new ConnectorRuntimeProperties();
        properties.setDefaultPollingInterval(Duration.ofSeconds(1));
        properties.setInitialBackoff(Duration.ofMillis(100));
        properties.setMaxBackoff(Duration.ofSeconds(1));
        properties.setJitterRatio(0.0);
        return properties;
    }

    private static SourceRuntimeConfig config(
        long version,
        String status,
        Map<String, Object> adapterConfig
    ) {
        return new SourceRuntimeConfig(
            "source-1",
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            AdapterType.GENERIC_HTTP_POLLING,
            ProtocolType.HTTP,
            TransportType.HTTP,
            SourceStatus.parse(status),
            "mapping.v1",
            "adapter.v1",
            Map.of(),
            adapterConfig,
            Map.of(),
            "default",
            version
        );
    }

    private static IncomingTelemetryMessage message(SourceRuntimeConfig config) {
        return new IncomingTelemetryMessage(
            config.sourceId(),
            config.deviceId(),
            config.accountId(),
            Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T00:00:00Z"),
            Map.of("temperature", 4.2),
            new TelemetryOrigin(
                config.adapterType(),
                config.protocol(),
                config.transport(),
                "test-active-adapter",
                Map.of()
            ),
            IngestionContext.empty(),
            false
        );
    }

    private static AdapterManifest manifest(AdapterCapability capability) {
        return manifest(
            AdapterType.GENERIC_HTTP_POLLING,
            TransportType.HTTP,
            ProtocolType.HTTP,
            capability
        );
    }

    private static AdapterManifest manifest(
        AdapterType adapterType,
        TransportType transport,
        ProtocolType protocol,
        AdapterCapability capability
    ) {
        return new AdapterManifest(
            "test-active-adapter",
            adapterType,
            "Test active adapter",
            transport,
            protocol,
            AdapterCapabilities.of(capability),
            "v1"
        );
    }

    private static final class RecordingPollingAdapter implements PollingTelemetryAdapter {

        private final IncomingTelemetryMessage message;
        private int polls;

        private RecordingPollingAdapter(IncomingTelemetryMessage message) {
            this.message = message;
        }

        @Override
        public List<IncomingTelemetryMessage> poll(SourceRuntimeConfig sourceRuntimeConfig) {
            polls++;
            return List.of(message);
        }

        @Override
        public AdapterManifest manifest() {
            return ConnectorSupervisorTest.manifest(AdapterCapability.POLLING);
        }
    }

    private static final class SelectivePollingAdapter implements PollingTelemetryAdapter {

        private final String failingSourceId;
        private final IncomingTelemetryMessage message;

        private SelectivePollingAdapter(String failingSourceId, IncomingTelemetryMessage message) {
            this.failingSourceId = failingSourceId;
            this.message = message;
        }

        @Override
        public List<IncomingTelemetryMessage> poll(SourceRuntimeConfig sourceRuntimeConfig) {
            if (failingSourceId.equals(sourceRuntimeConfig.sourceId())) {
                throw new IllegalStateException("source timeout");
            }
            return List.of(message);
        }

        @Override
        public AdapterManifest manifest() {
            return ConnectorSupervisorTest.manifest(AdapterCapability.POLLING);
        }
    }

    private static final class FailingPollingAdapter implements PollingTelemetryAdapter {

        private final AdapterManifest manifest;

        private FailingPollingAdapter(AdapterManifest manifest) {
            this.manifest = manifest;
        }

        @Override
        public List<IncomingTelemetryMessage> poll(SourceRuntimeConfig sourceRuntimeConfig) {
            throw new AdapterFailure(AdapterFailure.Code.TIMEOUT, null);
        }

        @Override
        public AdapterManifest manifest() {
            return manifest;
        }
    }

    private static final class RecordingSubscriptionAdapter
        implements SubscriptionTelemetryAdapter
    {

        private final AdapterManifest manifest;
        private int starts;
        private int stops;
        private SubscriptionTelemetrySink sink;

        private RecordingSubscriptionAdapter() {
            this(ConnectorSupervisorTest.manifest(AdapterCapability.SUBSCRIPTION));
        }

        private RecordingSubscriptionAdapter(AdapterManifest manifest) {
            this.manifest = manifest;
        }

        @Override
        public void startSubscription(
            SourceRuntimeConfig sourceRuntimeConfig,
            SubscriptionTelemetrySink sink
        ) {
            starts++;
            this.sink = sink;
        }

        @Override
        public void stopSubscription(SourceRuntimeConfig sourceRuntimeConfig) {
            stops++;
        }

        @Override
        public AdapterManifest manifest() {
            return manifest;
        }
    }

    private static final class RecordingPipeline implements TelemetryIngestionPipeline {

        private final List<IncomingTelemetryMessage> ingested = new java.util.ArrayList<>();

        @Override
        public IngestionResult ingest(IncomingTelemetryMessage message) {
            ingested.add(message);
            return new IngestionResult(IngestionResult.Outcome.ACCEPTED, UUID.randomUUID());
        }
    }

    private static final class ManualLeaseManager implements ConnectorLeaseManager {

        private boolean allowAcquire = true;
        private boolean allowRenew = true;
        private long fencingSequence;
        private final Map<UUID, ConnectorLease> leases = new java.util.HashMap<>();

        @Override
        public Optional<ConnectorLease> acquire(UUID dataSourceId) {
            if (!allowAcquire) {
                return Optional.empty();
            }
            ConnectorLease lease = leases.computeIfAbsent(dataSourceId, ignored ->
                new ConnectorLease(dataSourceId, "manual-test-owner", ++fencingSequence)
            );
            return Optional.of(lease);
        }

        @Override
        public Optional<ConnectorLease> renew(ConnectorLease lease) {
            return allowRenew && isCurrent(lease) ? Optional.of(lease) : Optional.empty();
        }

        @Override
        public void release(ConnectorLease lease) {
            leases.remove(lease.dataSourceId(), lease);
        }

        @Override
        public boolean isCurrent(ConnectorLease lease) {
            return lease != null && lease.equals(leases.get(lease.dataSourceId()));
        }

        @Override
        public Optional<ConnectorLease> current(UUID dataSourceId) {
            return Optional.ofNullable(leases.get(dataSourceId));
        }

        private void failOver(UUID dataSourceId) {
            leases.put(
                dataSourceId,
                new ConnectorLease(dataSourceId, "manual-test-owner", ++fencingSequence)
            );
        }
    }

    private static final class MutableClock extends Clock {

        private volatile Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
