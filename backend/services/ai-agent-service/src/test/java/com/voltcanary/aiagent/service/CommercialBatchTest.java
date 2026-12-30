package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.OrganizationSelection;
import com.voltcanary.common.web.UsageDenied;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class CommercialBatchTest {

    private static final String DIGEST = "reviewed-content";
    private static final String SERVICE_PROOF = "fixture";
    private static final long REMAINING_SLOTS = 2;

    private AgentAction action(AgentTool tool) {
        return new AgentAction(UUID.randomUUID(), tool, "", "", true, Map.of());
    }

    @Test
    void reservesAllDevicesBeforeDispatchAndClearsForwardingOnCompletion() {
        var account = UUID.randomUUID();
        var client = mock(CommercialClient.class);
        var plan = mock(AgentPlan.class);
        var actions = List.of(
            action(AgentTool.CREATE_DEVICE),
            action(AgentTool.CREATE_DEMO_DEVICE),
            action(AgentTool.CREATE_DEVICE)
        );
        when(plan.id()).thenReturn(UUID.randomUUID());
        when(plan.actions()).thenReturn(actions);
        var request = new Commercial.Request(
            account,
            plan.id(),
            Commercial.Meter.DEVICE,
            actions.size(),
            0,
            0,
            DIGEST
        );
        var error = new UsageDenied(
            new Commercial.Decision(
                Commercial.Reason.EXHAUSTED,
                Commercial.Recovery.WAIT_OR_UPGRADE,
                Commercial.Meter.DEVICE,
                REMAINING_SLOTS,
                null
            )
        );
        var issued = new Commercial.Permit(
            new Commercial.Decision(
                Commercial.Reason.AVAILABLE,
                Commercial.Recovery.CONTINUE,
                Commercial.Meter.DEVICE,
                0,
                null
            ),
            Commercial.Phase.RESERVED,
            Instant.MAX,
            false
        );
        when(client.require(request)).thenThrow(error).thenReturn(issued);
        assertThatThrownBy(() ->
            ReviewedDeviceBatch.reserve(client, account, plan, DIGEST)
        ).isSameAs(error);
        RequestContextHolder.setRequestAttributes(
            new ServletRequestAttributes(new MockHttpServletRequest())
        );
        try {
            ReviewedDeviceBatch.bind(ReviewedDeviceBatch.reserve(client, account, plan, DIGEST));
            var headers = new HttpHeaders();
            ReviewedDeviceBatch.forward(headers, SERVICE_PROOF);
            assertThat(headers.getFirst(Commercial.BATCH)).isEqualTo(plan.id().toString());
            assertThat(headers.getFirst(OrganizationSelection.AGENT_PROOF)).isEqualTo(
                SERVICE_PROOF
            );
            ReviewedDeviceBatch.bind(null);
            var next = new HttpHeaders();
            ReviewedDeviceBatch.forward(next, SERVICE_PROOF);
            assertThat(next.isEmpty()).isTrue();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
