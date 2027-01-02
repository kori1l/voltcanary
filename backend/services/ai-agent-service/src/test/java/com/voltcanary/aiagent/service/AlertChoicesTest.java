package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.AlertFixture.AUTH;
import static com.voltcanary.aiagent.service.AlertFixture.FRIDGE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Page;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.common.events.alert.AlertStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AlertChoicesTest {

    private final AlertReads alerts = mock(AlertReads.class);
    private final AlertDestinationReads destinations = mock(AlertDestinationReads.class);
    private final PrimaryDeviceReads devices = mock(PrimaryDeviceReads.class);
    private final AlertChoices choices = new AlertChoices(alerts, destinations, devices);

    @BeforeEach
    void owners() {
        when(destinations.channels(AUTH)).thenReturn(AlertFixture.channels());
        when(devices.device(FRIDGE, AUTH)).thenReturn(AlertFixture.json("{\"name\":\"Fridge 3\"}"));
        when(alerts.alerts(any(), anyInt(), eq(AUTH))).thenReturn(new Page(List.of(), 0));
    }

    @Test
    void anActionSeesOnlyCurrentAlertsAndTheSelectedOne() {
        var open = AlertFixture.alert(UUID.randomUUID(), null, AlertStatus.OPEN);
        var selected = AlertFixture.alert(UUID.randomUUID(), null, AlertStatus.RESOLVED);
        when(
            alerts.alerts(
                argThat(filter -> filter != null && filter.status() == AlertStatus.OPEN),
                anyInt(),
                eq(AUTH)
            )
        ).thenReturn(new Page(List.of(open), 1));
        when(alerts.alert(selected.id(), AUTH)).thenReturn(selected);

        var context = choices.load(
            AgentTool.ACKNOWLEDGE_ALERT,
            List.of(),
            selected.id().toString(),
            AUTH
        );

        assertThat(context.toString()).contains(
            open.id().toString(),
            selected.id().toString(),
            "Fridge 3"
        );
        verify(alerts, never()).alerts(
            argThat(filter -> filter != null && filter.status() == AlertStatus.RESOLVED),
            anyInt(),
            any()
        );
        assertThatCode(() ->
            AlertChoices.require(
                AgentTool.ACKNOWLEDGE_ALERT,
                Map.of("alertId", open.id().toString()),
                context
            )
        ).doesNotThrowAnyException();
    }

    @Test
    void aRecordOutsideTheListIsRejectedBeforeAnyReview() {
        var context = choices.load(AgentTool.RESOLVE_ALERT, List.of(), null, AUTH);
        for (Map<String, Object> payload : List.of(
            Map.<String, Object>of(),
            Map.<String, Object>of("alertId", UUID.randomUUID().toString())
        )) {
            assertThatThrownBy(() ->
                AlertChoices.require(AgentTool.RESOLVE_ALERT, payload, context)
            ).hasMessageContaining("ALERT_CHOICE_REQUIRED");
        }
    }

    @Test
    void ruleChoicesDescribeTheCurrentSettings() {
        var rule = AlertFixture.rule(UUID.randomUUID());
        when(alerts.rules(any(), anyInt(), eq(AUTH))).thenReturn(List.of(rule));
        var context = choices.load(AgentTool.UPDATE_ALERT_RULE, List.of(), null, AUTH);
        assertThat(context).containsKeys(AlertChoices.RULES, AlertRecipients.CONTEXT_KEY);
        assertThat(context.toString()).contains(
            rule.id().toString(),
            "recipients=Day shift",
            "openingDelaySeconds=300",
            "Night shift"
        );
    }
}
