package com.voltcanary.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import com.voltcanary.simulator.client.VehicleSimulationTarget;
import com.voltcanary.simulator.domain.SimulationProfile;
import com.voltcanary.simulator.domain.SimulationProtocol;
import com.voltcanary.simulator.domain.SimulationRun;
import com.voltcanary.simulator.domain.SimulationRunStatus;
import com.voltcanary.simulator.dto.SaveSimulationConfigRequest;
import com.voltcanary.simulator.repository.SimulationRunRepository;
import com.voltcanary.simulator.runner.SimulationRunManager;
import com.voltcanary.simulator.runner.SimulationRunner;
import com.voltcanary.simulator.sender.HttpTelemetrySender;
import com.voltcanary.simulator.service.SimulationProfileService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** One tick of a running simulation: what is checked, sent and written. */
@SpringBootTest(
    properties = { "spring.datasource.url=jdbc:h2:mem:simulation-tick-test;DB_CLOSE_DELAY=-1" }
)
class SimulationTickTest {

    private static final String SOURCE_TOKEN = "vc_src_live_test_token";

    private final UUID user = UUID.randomUUID();
    private final UUID device = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();

    @Autowired
    private SimulationProfileService profiles;

    @Autowired
    private SimulationRunManager manager;

    @Autowired
    private SimulationRunRepository runs;

    @MockitoBean
    private VehicleSimulationTarget target;

    @MockitoBean
    private CommercialClient commercial;

    @MockitoBean
    private SimulationRunner runner;

    @MockitoBean
    private HttpTelemetrySender sender;

    private final ScheduledFuture<?> future = mock(ScheduledFuture.class);
    private UUID runId;
    private Runnable tick;

    @BeforeEach
    void startRun() {
        doReturn(account).when(target).account(any());
        doReturn(true).when(sender).supports(SimulationProtocol.HTTP);
        var scheduled = new AtomicReference<Runnable>();
        doAnswer(call -> {
            scheduled.set(call.getArgument(1));
            return future;
        })
            .when(runner)
            .schedule(any(), any(), anyLong());
        profiles.save(
            user,
            device,
            new SaveSimulationConfigRequest(
                UUID.randomUUID(),
                "tick",
                SimulationProfile.FRIDGE,
                SimulationProtocol.HTTP,
                YAML,
                SOURCE_TOKEN
            )
        );
        runId = manager.start(user, device).runId();
        tick = scheduled.get();
    }

    @Test
    void aTickSendsOnePointAndExtendsTheLease() {
        change(run -> run.setLeaseUntil(Instant.EPOCH));

        tick.run();

        verify(sender).send(
            argThat(point -> point.sourceId().equals("sim-tick")),
            eq(SOURCE_TOKEN)
        );
        assertThat(run().getGeneratedPoints()).isEqualTo(1);
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.RUNNING);
        assertThat(run().getLeaseUntil()).isAfter(Instant.now());
    }

    @Test
    void aRefusedAllowanceStopsTheRunWithoutSending() {
        doThrow(new UsageDenied(denial())).when(commercial).require(any());

        tick.run();

        verify(sender, never()).send(any(), any());
        verify(future).cancel(false);
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.STOPPED);
        assertThat(run().getStopReason()).isEqualTo(Commercial.Reason.EXPIRED.name());
    }

    @Test
    void aRunOwnedByAnotherReplicaIsLeftAlone() {
        change(run -> run.setLeaseOwner("other-replica"));

        tick.run();

        verify(sender, never()).send(any(), any());
        verify(future).cancel(false);
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.RUNNING);
        assertThat(run().getLeaseOwner()).isEqualTo("other-replica");
    }

    @Test
    void aStopRequestedOnAnotherReplicaIsCompleted() {
        change(run -> {
            run.setStatus(SimulationRunStatus.STOPPING);
            run.setStopReason("Stopped elsewhere");
        });

        tick.run();

        verify(sender, never()).send(any(), any());
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.STOPPED);
        assertThat(run().getStopReason()).isEqualTo("Stopped elsewhere");
        verifySlotReleased();
    }

    @Test
    void aFailedSendFailsTheRunAndReleasesTheSlot() {
        doThrow(new IllegalStateException("send failed")).when(sender).send(any(), any());

        tick.run();

        verify(future).cancel(false);
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.FAILED);
        assertThat(run().getLastError()).isEqualTo("send failed");
        assertThat(run().getGeneratedPoints()).isZero();
        verifySlotReleased();
    }

    @Test
    void remoteCallsHappenWithoutAnOpenTransaction() {
        var transactions = new ArrayList<Boolean>();
        doAnswer(call -> {
            transactions.add(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        })
            .when(commercial)
            .require(any());
        doAnswer(call -> {
            transactions.add(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        })
            .when(sender)
            .send(any(), any());

        tick.run();

        assertThat(transactions).containsExactly(false, false);
    }

    @Test
    void aLeaseLostWhileUsageIsAskedPreventsTheSend() {
        doAnswer(call -> {
            change(run -> run.setLeaseOwner("other-replica"));
            return null;
        })
            .when(commercial)
            .require(any());

        tick.run();

        verify(sender, never()).send(any(), any());
        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.RUNNING);
        assertThat(run().getLeaseOwner()).isEqualTo("other-replica");
    }

    @Test
    void aStopDuringTheSendIsNotOverwritten() {
        doAnswer(call -> manager.stop(device, "Stopped during the send"))
            .when(sender)
            .send(any(), any());

        tick.run();

        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.STOPPED);
        assertThat(run().getStopReason()).isEqualTo("Stopped during the send");
        assertThat(run().getGeneratedPoints()).isZero();
    }

    @Test
    void aFailureAfterAStopDoesNotTurnTheRunIntoAFailedOne() {
        doAnswer(call -> {
            manager.stop(device, "Stopped during the send");
            throw new IllegalStateException("send failed");
        })
            .when(sender)
            .send(any(), any());

        tick.run();

        assertThat(run().getStatus()).isEqualTo(SimulationRunStatus.STOPPED);
        assertThat(run().getLastError()).isNull();
    }

    private void verifySlotReleased() {
        verify(commercial).settle(argThat(settlement -> settlement.operation().equals(runId)));
    }

    private void change(Consumer<SimulationRun> change) {
        SimulationRun run = run();
        change.accept(run);
        runs.saveAndFlush(run);
    }

    private SimulationRun run() {
        return runs.findById(runId).orElseThrow();
    }

    private static Commercial.Decision denial() {
        return new Commercial.Decision(
            Commercial.Reason.EXPIRED,
            Commercial.Recovery.CONTACT_OPERATOR,
            Commercial.Meter.SIMULATOR,
            0,
            null
        );
    }

    private static final String YAML = """
    schemaVersion: 1
    simulator:
      name: tick
      profile: FRIDGE
      protocol: HTTP
    target:
      sourceId: sim-tick
    schedule:
      interval: 1h
      duration: 1h
    metrics:
      activePowerW:
        type: constant
        value: 120.0
    """;
}
