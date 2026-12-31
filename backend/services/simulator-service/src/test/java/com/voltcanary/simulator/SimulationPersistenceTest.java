package com.voltcanary.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.dto.SaveSimulationConfigRequest;
import com.voltcanary.simulator.repository.SimulationConfigRepository;
import com.voltcanary.simulator.repository.SimulationRunEventRepository;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.runner.SimulationRunManager;
import com.voltcanary.simulator.runner.SimulationRunQueries;
import com.voltcanary.simulator.runner.SimulationRunReconciliation;
import com.voltcanary.simulator.runner.SimulationRunner;
import com.voltcanary.simulator.service.SimulationProfileService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:h2:mem:simulation-persistence-test;DB_CLOSE_DELAY=-1",
    }
)
class SimulationPersistenceTest {

    @MockitoBean
    private com.voltcanary.simulator.client.VehicleSimulationTarget target;

    private final UUID ownerAccount = UUID.randomUUID();

    @MockitoBean
    private com.voltcanary.common.web.CommercialClient commercial;

    @Test
    void expiredTrialStopsRunningJobAndRefusesAnotherStart() {
        var user = UUID.randomUUID();
        var device = UUID.randomUUID();
        profileService.save(user, device, request(UUID.randomUUID(), "sim-trial", "trial"));
        var run = runManager.start(user, device);
        verify(commercial).require(
            com.voltcanary.common.web.Commercial.Request.one(
                ownerAccount,
                run.runId(),
                com.voltcanary.common.web.Commercial.Meter.SIMULATOR
            )
        );
        var denial = new com.voltcanary.common.web.Commercial.Decision(
            com.voltcanary.common.web.Commercial.Reason.EXPIRED,
            com.voltcanary.common.web.Commercial.Recovery.CONTACT_OPERATOR,
            com.voltcanary.common.web.Commercial.Meter.SIMULATOR,
            0,
            null
        );
        org.mockito.Mockito.doThrow(new com.voltcanary.common.web.UsageDenied(denial))
            .when(commercial)
            .require(any());
        doReturn(Map.of(run.runId(), denial)).when(commercial).reserveSimulatorRuns(anyList());
        reconciliation.reconcileExpiredLeases();
        verify(scheduledFuture).cancel(false);
        assertThat(runRepository.findById(run.runId()).orElseThrow().getStatus()).isEqualTo(
            SimulationRunStatus.STOPPED
        );
        assertThatThrownBy(() -> runManager.start(user, device)).isInstanceOf(
            com.voltcanary.common.web.UsageDenied.class
        );
    }

    @Test
    void usageIsReservedWithoutAnOpenTransaction() {
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        profileService.save(user, device, request(UUID.randomUUID(), "sim-no-tx", "no-tx"));
        var transactionOpen = new AtomicBoolean(true);
        doAnswer(call -> {
            transactionOpen.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        })
            .when(commercial)
            .require(any());

        var started = runManager.start(user, device);

        assertThat(started.status()).isEqualTo(SimulationRunStatus.RUNNING);
        assertThat(transactionOpen).isFalse();
        // Runs that other tests left behind can be settled here, but not the new one.
        verify(commercial, never()).settle(
            argThat(settlement -> settlement.operation().equals(started.runId()))
        );
    }

    @Test
    void theSlotIsReleasedWhenTheRunCannotBeWritten() {
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        profileService.save(user, device, request(source, "sim-lost-race", "lost-race"));
        var config = configRepository.findByDeviceId(device).orElseThrow();
        var reserved = new AtomicReference<Commercial.Request>();
        doAnswer(call -> {
            reserved.set(call.getArgument(0));
            // Another replica starts the same device while this one waits for the answer.
            var other = activeRun(config.getId(), config.getAccountId(), device, source);
            other.setLeaseUntil(Instant.now().plusSeconds(300));
            runRepository.saveAndFlush(other);
            return null;
        })
            .when(commercial)
            .require(any());

        assertThatThrownBy(() -> runManager.start(user, device))
            .isInstanceOf(ApplicationFailure.class)
            .hasFieldOrPropertyWithValue("code", SimulationFailure.ALREADY_RUNNING);

        verify(commercial).settle(
            new Commercial.Settlement(
                ownerAccount,
                reserved.get().operation(),
                Commercial.Outcome.SUCCESS,
                null,
                null,
                null
            )
        );
        assertThat(runRepository.findById(reserved.get().operation())).isEmpty();
        verify(simulationRunner, never()).schedule(any(), any(), anyLong());
    }

    @Autowired
    private SimulationProfileService profileService;

    @Autowired
    private SimulationRunManager runManager;

    @Autowired
    private SimulationRunQueries runQueries;

    @Autowired
    private SimulationRunReconciliation reconciliation;

    @Autowired
    private SimulationRunEventRepository runEventRepository;

    @Autowired
    private SimulationRunRepository runRepository;

    @Autowired
    private SimulationConfigRepository configRepository;

    @MockitoBean
    private SimulationRunner simulationRunner;

    private ScheduledFuture<?> scheduledFuture;

    @BeforeEach
    void setUp() {
        doReturn(ownerAccount).when(target).account(any());
        scheduledFuture = mock(ScheduledFuture.class);
        doReturn(scheduledFuture).when(simulationRunner).schedule(any(), any(), anyLong());
    }

    @Test
    void runHistoryPagesAreBoundedStableAndDeviceScoped() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        profileService.save(userId, deviceId, request(source, "sim-history-pages", "pages"));
        var config = configRepository.findByDeviceId(deviceId).orElseThrow();
        Instant timestamp = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 1; i <= 7; i++) {
            var run = activeRun(config.getId(), config.getAccountId(), deviceId, source);
            run.setId(new UUID(0, i));
            run.setStartedAt(timestamp);
            run.setStatus(SimulationRunStatus.STOPPED);
            run.setActiveKey(null);
            runRepository.saveAndFlush(run);
        }
        var foreign = activeRun(config.getId(), config.getAccountId(), UUID.randomUUID(), source);
        runRepository.saveAndFlush(foreign);
        var first = runQueries.runs(deviceId, 0, 3);
        var second = runQueries.runs(deviceId, 1, 3);
        var third = runQueries.runs(deviceId, 2, 3);
        assertThat(first.totalElements()).isEqualTo(7);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(first.content())
            .extracting("runId")
            .containsExactly(new UUID(0, 7), new UUID(0, 6), new UUID(0, 5));
        assertThat(second.content())
            .extracting("runId")
            .containsExactly(new UUID(0, 4), new UUID(0, 3), new UUID(0, 2));
        assertThat(third.content()).extracting("runId").containsExactly(new UUID(0, 1));
        assertThat(runQueries.runs(deviceId, 3, 3).content()).isEmpty();
        assertThatThrownBy(() -> runQueries.runs(deviceId, -1, 25)).isInstanceOf(
            ApplicationFailure.class
        );
        assertThatThrownBy(() -> runQueries.runs(deviceId, 0, 101)).isInstanceOf(
            ApplicationFailure.class
        );
    }

    @Test
    void aSavedCredentialIsRetainedOnlyForTheSameSource() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID firstSource = UUID.randomUUID();
        UUID secondSource = UUID.randomUUID();
        profileService.save(userId, deviceId, request(firstSource, "sim-first", "original"));

        var sameSource = profileService.save(
            userId,
            deviceId,
            new SaveSimulationConfigRequest(
                firstSource,
                "rename",
                SimulationProfile.FRIDGE,
                SimulationProtocol.HTTP,
                yaml("sim-first", "rename"),
                null
            )
        );
        assertThat(sameSource.hasSourceToken()).isTrue();

        var changedSource = profileService.save(
            userId,
            deviceId,
            new SaveSimulationConfigRequest(
                secondSource,
                "rebind",
                SimulationProfile.FRIDGE,
                SimulationProtocol.HTTP,
                yaml("sim-second", "rebind"),
                null
            )
        );
        assertThat(changedSource.hasSourceToken()).isFalse();
        assertThat(
            configRepository.findByDeviceId(deviceId).orElseThrow().getSourceToken()
        ).isNull();
        assertThatThrownBy(() -> runManager.start(userId, deviceId))
            .isInstanceOf(ApplicationFailure.class)
            .hasMessageContaining("Simulation source token is missing");
    }

    @Test
    void savesConfigVersionsAndRunHistory() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID dataSourceId = UUID.randomUUID();

        profileService.save(userId, deviceId, request(dataSourceId, "sim-fridge-001", "v1"));
        profileService.save(userId, deviceId, request(dataSourceId, "sim-fridge-001", "v2"));

        assertThat(profileService.versions(deviceId)).extracting("version").containsExactly(2, 1);

        var started = runManager.start(userId, deviceId);
        assertThat(started.status()).isEqualTo(SimulationRunStatus.RUNNING);

        var stopped = runManager.stop(deviceId, "test complete");
        assertThat(stopped.status()).isEqualTo(SimulationRunStatus.STOPPED);
        verify(scheduledFuture).cancel(false);

        var detail = runQueries.run(started.runId());
        assertThat(detail.events())
            .extracting("eventType")
            .containsExactly(
                SimulationRunStatus.STARTING,
                SimulationRunStatus.RUNNING,
                SimulationRunStatus.STOPPING,
                SimulationRunStatus.STOPPED
            );
        assertThat(runEventRepository.findByRunIdOrderByCreatedAtAsc(started.runId())).hasSize(4);
    }

    @Test
    void rejectsStartWhenAnotherReplicaOwnsActiveLease() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID dataSourceId = UUID.randomUUID();

        profileService.save(
            userId,
            deviceId,
            request(dataSourceId, "sim-fridge-active-lease", "active-lease")
        );
        var config = configRepository.findByDeviceId(deviceId).orElseThrow();
        SimulationRun run = activeRun(
            config.getId(),
            config.getAccountId(),
            deviceId,
            dataSourceId
        );
        run.setLeaseUntil(Instant.now().plusSeconds(300));
        runRepository.saveAndFlush(run);

        assertThatThrownBy(() -> runManager.start(userId, deviceId))
            .isInstanceOf(ApplicationFailure.class)
            .hasFieldOrPropertyWithValue("code", SimulationFailure.ALREADY_RUNNING);
    }

    @Test
    void startsAfterExpiredReplicaLeaseIsReconciled() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID dataSourceId = UUID.randomUUID();

        profileService.save(
            userId,
            deviceId,
            request(dataSourceId, "sim-fridge-expired-lease", "expired-lease")
        );
        var config = configRepository.findByDeviceId(deviceId).orElseThrow();
        SimulationRun run = activeRun(
            config.getId(),
            config.getAccountId(),
            deviceId,
            dataSourceId
        );
        run.setLeaseUntil(Instant.now().minusSeconds(1));
        runRepository.saveAndFlush(run);

        var started = runManager.start(userId, deviceId);

        assertThat(started.status()).isEqualTo(SimulationRunStatus.RUNNING);
        assertThat(runRepository.findById(run.getId()).orElseThrow().getStatus()).isEqualTo(
            SimulationRunStatus.STOPPED
        );
    }

    @Test
    void extendsActiveRunLeaseWithNamedParameters() {
        UUID userId = UUID.randomUUID();
        UUID deviceId = UUID.randomUUID();
        UUID dataSourceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Instant leaseUntil = Instant.now().plusSeconds(120).truncatedTo(ChronoUnit.MICROS);

        profileService.save(
            userId,
            deviceId,
            request(dataSourceId, "sim-fridge-lease-extension", "lease-extension")
        );
        var config = configRepository.findByDeviceId(deviceId).orElseThrow();
        SimulationRun run = activeRun(
            config.getId(),
            config.getAccountId(),
            deviceId,
            dataSourceId
        );
        run.setId(runId);
        run.setLeaseOwner("simulator-test-replica");
        runRepository.saveAndFlush(run);

        int updated = runRepository.extendLease(runId, "simulator-test-replica", leaseUntil);

        assertThat(updated).isEqualTo(1);
        assertThat(runRepository.findById(runId).orElseThrow().getLeaseUntil()).isEqualTo(
            leaseUntil
        );
    }

    private SimulationRun activeRun(
        UUID configId,
        UUID accountId,
        UUID deviceId,
        UUID dataSourceId
    ) {
        SimulationRun run = new SimulationRun();
        run.setId(UUID.randomUUID());
        run.setConfigId(configId);
        run.setAccountId(accountId);
        run.setDeviceId(deviceId);
        run.setDataSourceId(dataSourceId);
        run.setStatus(SimulationRunStatus.RUNNING);
        run.setStartedAt(Instant.now());
        run.setGeneratedPoints(0);
        run.setActiveKey("ACTIVE");
        run.setLeaseOwner("other-replica");
        return run;
    }

    private SaveSimulationConfigRequest request(UUID dataSourceId, String sourceId, String name) {
        return new SaveSimulationConfigRequest(
            dataSourceId,
            name,
            SimulationProfile.FRIDGE,
            SimulationProtocol.HTTP,
            yaml(sourceId, name),
            "vc_src_live_test_token"
        );
    }

    private String yaml(String sourceId, String name) {
        return """
        schemaVersion: 1
        simulator:
          name: %s
          profile: FRIDGE
          protocol: HTTP
        target:
          sourceId: %s
        schedule:
          interval: 1h
          duration: 1h
        metrics:
          activePowerW:
            type: constant
            value: 120.0
          voltageV:
            type: constant
            value: 230.0
        """.formatted(name, sourceId);
    }
}
