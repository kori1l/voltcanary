package com.voltcanary.aiagent.service;

import static com.voltcanary.aiagent.service.AlertFixture.AUTH;
import static com.voltcanary.aiagent.service.AlertFixture.DAY;
import static com.voltcanary.aiagent.service.AlertFixture.FRIDGE;
import static com.voltcanary.aiagent.service.AlertFixture.LATER;
import static com.voltcanary.aiagent.service.AlertFixture.NIGHT;
import static com.voltcanary.aiagent.service.AlertFixture.OPENED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import com.voltcanary.aiagent.port.AlertReads;
import com.voltcanary.aiagent.port.AlertReads.Alert;
import com.voltcanary.aiagent.port.AlertReads.Delivery;
import com.voltcanary.aiagent.port.AlertReads.Page;
import com.voltcanary.aiagent.port.PrimaryDeviceReads;
import com.voltcanary.aiagent.port.TelemetryEvidenceReads;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.alert.AlertStatus;
import com.voltcanary.common.events.alert.NotificationAttemptStatus;
import com.voltcanary.common.events.alert.NotificationChannelType;
import com.voltcanary.common.events.alert.NotificationEventType;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AlertAnswersTest {

    private static final Instant NOW = Instant.parse("2027-01-01T11:00:00Z");

    private final AlertReads alerts = mock(AlertReads.class);
    private final AlertDestinationReads destinations = mock(AlertDestinationReads.class);
    private final PrimaryDeviceReads devices = mock(PrimaryDeviceReads.class);
    private final TelemetryEvidenceReads telemetry = mock(TelemetryEvidenceReads.class);
    private final AlertAnswers answers = new AlertAnswers(
        alerts,
        destinations,
        devices,
        Clock.fixed(NOW, ZoneOffset.UTC)
    );
    private final AlertExplanation explanation = new AlertExplanation(
        alerts,
        destinations,
        devices,
        telemetry
    );

    @BeforeEach
    void owners() {
        when(destinations.channels(AUTH)).thenReturn(AlertFixture.channels());
        when(devices.device(FRIDGE, AUTH)).thenReturn(AlertFixture.json("{\"name\":\"Fridge 3\"}"));
        when(alerts.alerts(any(), anyInt(), eq(AUTH))).thenReturn(new Page(List.of(), 0));
    }

    private void stored(AlertStatus status, long total, Alert... found) {
        when(
            alerts.alerts(
                new AlertReads.Filter(null, null, status, null, null, null),
                AlertAnswersTest.PAGE,
                AUTH
            )
        ).thenReturn(new Page(List.of(found), total));
    }

    private static final int PAGE = 10;

    @Test
    void currentAlertsAreOpenAndAcknowledgedOnesWithTheirRealState() {
        stored(
            AlertStatus.OPEN,
            1,
            AlertFixture.alert(UUID.randomUUID(), UUID.randomUUID(), AlertStatus.OPEN)
        );
        stored(
            AlertStatus.ACKNOWLEDGED,
            1,
            AlertFixture.alert(UUID.randomUUID(), UUID.randomUUID(), AlertStatus.ACKNOWLEDGED)
        );
        stored(
            AlertStatus.RESOLVED,
            1,
            AlertFixture.alert(UUID.randomUUID(), UUID.randomUUID(), AlertStatus.RESOLVED)
        );

        var answer = answers.alerts(Map.of(), AUTH);

        assertThat(answer).containsEntry("total", 2L);
        assertThat(answer.get("summary").toString())
            .contains("need attention: 2", NOW.toString(), "1. ", "2. ", "Fridge 3")
            .contains("nobody has taken it into work")
            .contains("in work since " + LATER)
            .doesNotContain("closed");
    }

    @Test
    void anEmptyListDoesNotClaimThatTheEquipmentWorks() {
        assertThat(answers.alerts(Map.of(), AUTH).get("summary").toString()).contains(
            "There are no open alerts",
            "does not prove that the equipment works"
        );
    }

    @Test
    void aLongListStatesTheFullCount() {
        var found = new Alert[PAGE];
        for (int index = 0; index < PAGE; index++) {
            found[index] = AlertFixture.alert(
                UUID.randomUUID(),
                UUID.randomUUID(),
                AlertStatus.OPEN
            );
        }
        stored(AlertStatus.OPEN, 34, found);
        assertThat(answers.alerts(Map.of(), AUTH).get("summary").toString()).contains(
            "Shown: 10 of 34"
        );
    }

    @Test
    void rulesOfADeviceIncludeWiderRulesAndItsOwnDisabledOnes() {
        var own = AlertFixture.rule(UUID.randomUUID());
        var wide = AlertFixture.rule(UUID.randomUUID(), Map.of(), AlertRuleScopeType.FLEET);
        when(alerts.effectiveRules(FRIDGE, AUTH)).thenReturn(List.of(own));
        when(alerts.rules(false, AlertAnswers.MAX_OWNER_RULES, AUTH)).thenReturn(
            List.of(wide, AlertFixture.rule(UUID.randomUUID()))
        );

        var answer = answers.rules(Map.of("deviceId", FRIDGE.toString()), AUTH);

        assertThat(answer).containsEntry("total", 2);
        assertThat(answer.get("summary").toString()).contains(
            "Device: Fridge 3",
            "temperatureC above 8 C",
            "300 s",
            "Recipients: Day shift"
        );
    }

    @Test
    void explanationStatesConditionReadingAndEachDelivery() {
        var rule = AlertFixture.rule(UUID.randomUUID());
        var alert = AlertFixture.alert(UUID.randomUUID(), rule.id(), AlertStatus.RESOLVED);
        when(alerts.alert(alert.id(), AUTH)).thenReturn(alert);
        when(alerts.rule(rule.id(), AUTH)).thenReturn(rule);
        when(alerts.deliveries(alert.id(), AUTH)).thenReturn(
            List.of(
                delivery(DAY, NotificationAttemptStatus.SENT, LATER),
                delivery(NIGHT, NotificationAttemptStatus.FAILED, null)
            )
        );
        when(
            telemetry.interval(eq(FRIDGE), eq("temperatureC"), eq(OPENED), any(), any(), eq(AUTH))
        ).thenReturn(
            AlertFixture.json(
                """
                {"series":[{"sourceId":"probe","unit":"C","count":1,
                 "maximum":{"value":9.5,"recordedAt":"2027-01-01T10:00:00Z"}}]}
                """
            )
        );

        var answer = explanation.read(Map.of("alertId", alert.id().toString()), AUTH);

        assertThat(answer.get("summary").toString())
            .contains("Fridge 3", "temperatureC above 8 C", "9.5 C at 2027-01-01T10:00:00Z")
            .contains("It closed automatically")
            .contains("Day shift, about the opening: sent at " + LATER)
            .contains("Night shift, about the opening: not delivered")
            .contains("not why")
            .doesNotContain("edited after");
        assertThat(answer.get("route").toString())
            .startsWith("/devices/" + FRIDGE)
            .contains(
                "metric=temperatureC",
                "from=2027-01-01T09%3A30%3A00Z&to=2027-01-01T10%3A30%3A00Z",
                "alertId=" + alert.id()
            );
    }

    @Test
    void missingDetailsAreNamedAndDoNotHideTheAlert() {
        UUID deleted = UUID.randomUUID();
        var alert = AlertFixture.alert(UUID.randomUUID(), deleted, AlertStatus.OPEN);
        when(alerts.alert(alert.id(), AUTH)).thenReturn(alert);
        when(alerts.rule(deleted, AUTH)).thenThrow(
            AiAgentFailure.RESOURCE_UNAVAILABLE.because("deleted")
        );
        when(alerts.deliveries(alert.id(), AUTH)).thenThrow(
            AiAgentFailure.CONTEXT_UNAVAILABLE.because("offline")
        );
        when(devices.device(FRIDGE, AUTH)).thenThrow(
            AiAgentFailure.RESOURCE_UNAVAILABLE.because("removed")
        );

        assertThat(
            explanation
                .read(Map.of("alertId", alert.id().toString()), AUTH)
                .get("summary")
                .toString()
        ).contains(
            "Fridge is warm",
            "device unavailable",
            "its condition is unknown",
            "state of the notifications is unavailable"
        );
    }

    @Test
    void aBuiltInCheckIsNotPresentedAsARuleOfTheCompany() {
        var alert = AlertFixture.alert(UUID.randomUUID(), null, AlertStatus.OPEN);
        when(alerts.alert(alert.id(), AUTH)).thenReturn(alert);
        when(alerts.deliveries(alert.id(), AUTH)).thenReturn(List.of());
        assertThat(
            explanation
                .read(Map.of("alertId", alert.id().toString()), AUTH)
                .get("summary")
                .toString()
        ).contains("built-in platform check", "No notifications were sent");
    }

    private static Delivery delivery(UUID channel, NotificationAttemptStatus status, Instant sent) {
        return new Delivery(
            channel,
            NotificationChannelType.WEBHOOK,
            NotificationEventType.ALERT_CREATED,
            status,
            null,
            sent
        );
    }
}
