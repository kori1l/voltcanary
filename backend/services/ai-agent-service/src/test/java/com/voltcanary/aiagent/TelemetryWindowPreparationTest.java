package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.routing.ModelProposalRejected;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import com.voltcanary.aiagent.port.PrimaryTelemetryReads;
import com.voltcanary.aiagent.port.WorkflowContextStore;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.DashboardCompositionCompiler;
import com.voltcanary.aiagent.service.DashboardDraftTarget;
import com.voltcanary.aiagent.service.DashboardPlanningContext;
import com.voltcanary.aiagent.service.PrimaryDomainPreparation;
import com.voltcanary.aiagent.service.TelemetryWindowMetrics;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TelemetryWindowPreparationTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID device = UUID.randomUUID();
    private final WorkflowContextStore contexts = mock(WorkflowContextStore.class);
    private final PlanStore reviews = mock(PlanStore.class);
    private final IntentPlans.ModelInput input = mock(
        IntentPlans.ModelInput.class,
        RETURNS_DEEP_STUBS
    );

    private PrimaryDomainPreparation domain() {
        return domain("OPEN_TELEMETRY_WINDOW");
    }

    private PrimaryDomainPreparation domain(String intent) {
        var step = mock(AssistantProtocol.StepState.class);
        when(step.stepId()).thenReturn("read");
        when(step.intentId()).thenReturn(intent);
        when(step.status()).thenReturn(StepStatus.PREPARING);
        when(input.state().steps()).thenReturn(List.of(step));
        when(input.state().step("read")).thenReturn(step);
        return new PrimaryDomainPreparation(
            mapper,
            new ProtocolValidator(mapper),
            mock(AuthorizedPlanningContext.class),
            new PrimaryDomainPreparation.Stores(
                mock(IntentPlanStore.class),
                reviews,
                contexts,
                mock(PrimaryReviewBindings.class)
            ),
            new PrimaryDomainPreparation.Dashboards(
                mock(DashboardPlanningContext.class),
                mock(DashboardCompositionCompiler.class),
                mock(DashboardDraftTarget.class)
            ),
            new PrimaryDomainPreparation.OwnerReads(
                mock(PrimaryDeviceReads.class),
                mock(PrimaryTelemetryReads.class),
                mock(com.voltcanary.aiagent.port.AlertDestinationReads.class)
            ),
            java.time.Clock.systemUTC()
        );
    }

    @Test
    void latestReadingUsesActualMetricChoicesButCanReportAnEmptyCatalogue() throws Exception {
        var domain = domain("READ_LATEST_TELEMETRY");
        catalogueFor(device);
        var response = mapper.createObjectNode().put("outcome", "PREPARED");
        var payload = response
            .putObject("command")
            .putObject("payload")
            .put("deviceId", device.toString());
        assertThatThrownBy(() -> domain.validateProposal(input, response)).isInstanceOf(
            ModelProposalRejected.class
        );
        payload.put("metric", "activePowerW");
        assertDoesNotThrow(() -> domain.validateProposal(input, response));
        when(contexts.load(any(), any(), any())).thenReturn(
            Optional.of(
                new AuthorizedPlanningContext.Prepared(
                    null,
                    Map.of(
                        "telemetryDeviceId",
                        device.toString(),
                        "telemetryMetricChoices",
                        List.of()
                    ),
                    List.of()
                )
            )
        );
        payload.remove("metric");
        assertDoesNotThrow(() -> domain.validateProposal(input, response));
        verifyNoInteractions(reviews);
    }

    private void catalogueFor(UUID selected) throws Exception {
        when(contexts.load(any(), any(), any())).thenReturn(
            Optional.of(
                new AuthorizedPlanningContext.Prepared(
                    null,
                    Map.of(
                        "telemetryDeviceId",
                        selected.toString(),
                        "telemetryMetricChoices",
                        TelemetryWindowMetrics.choices(
                            mapper.readTree("[{\"name\":\"activePowerW\",\"unit\":\"W\"}]")
                        )
                    ),
                    List.of()
                )
            )
        );
    }

    @Test
    void recordedInventedMetricIsRejectedBeforeReviewPersistence() throws Exception {
        var domain = domain();
        catalogueFor(device);
        var response = mapper.createObjectNode().put("outcome", "PREPARED");
        var payload = response.putObject("command").putObject("payload");
        payload.put("deviceId", device.toString()).put("metric", "ACTIVE_POWER");
        assertThatThrownBy(() -> domain.validateProposal(input, response))
            .isInstanceOf(ModelProposalRejected.class)
            .hasMessageContaining("MODEL_PROPOSAL_CONTRACT_INVALID");
        payload.put("metric", "activePowerW");
        assertDoesNotThrow(() -> domain.validateProposal(input, response));
        verifyNoInteractions(reviews);
    }

    @Test
    void metricCatalogueForAnotherDeviceCannotAuthorizeTheCommand() throws Exception {
        var domain = domain();
        catalogueFor(UUID.randomUUID());
        var response = mapper.createObjectNode().put("outcome", "PREPARED");
        response
            .putObject("command")
            .putObject("payload")
            .put("deviceId", device.toString())
            .put("metric", "activePowerW");
        assertThatThrownBy(() -> domain.validateProposal(input, response)).isInstanceOf(
            ModelProposalRejected.class
        );
        verifyNoInteractions(reviews);
    }

    @Test
    void absentWorkflowSnapshotRequestsContextInsteadOfAcceptingAnyMetric() {
        var domain = domain();
        when(contexts.load(any(), any(), any())).thenReturn(Optional.empty());
        var response = mapper.createObjectNode().put("outcome", "PREPARED");
        response
            .putObject("command")
            .putObject("payload")
            .put("deviceId", device.toString())
            .put("metric", "activePowerW");
        assertThatThrownBy(() -> domain.validateProposal(input, response)).isInstanceOf(
            ModelProposalRejected.class
        );
        verifyNoInteractions(reviews);
    }
}
