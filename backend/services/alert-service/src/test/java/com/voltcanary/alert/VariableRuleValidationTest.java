package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.alert.config.VariableRuleProperties;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.service.VariableRuleValidation;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.web.JacksonRestClients;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class VariableRuleValidationTest {

    private static final int VERSION = 3;

    private final UUID user = UUID.randomUUID();
    private final UUID account = UUID.randomUUID();
    private final UUID device = UUID.randomUUID();
    private final UUID variable = UUID.randomUUID();
    private final UUID source = UUID.randomUUID();
    private final AlertAccessService access = mock(AlertAccessService.class);
    private volatile HttpStatus status = HttpStatus.OK;
    private volatile boolean enabled = true;
    private HttpServer telemetry;
    private VariableRuleValidation validation;

    @BeforeEach
    void start() throws Exception {
        telemetry = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        telemetry.createContext("/", exchange -> {
            byte[] body = """
            [{"variableId":"%s","dataSourceId":"%s","unit":"C","enabled":%s}]
            """
                .formatted(variable, source, enabled)
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.value(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        telemetry.start();
        var properties = new VariableRuleProperties();
        properties.setTelemetryServiceBaseUrl(
            "http://127.0.0.1:" + telemetry.getAddress().getPort()
        );
        var internal = new AlertInternalProperties();
        internal.setServiceToken("test-token");
        validation = new VariableRuleValidation(
            new ObjectMapper(),
            access,
            properties,
            internal,
            JacksonRestClients.builder()
        );
        when(access.ownAccount(user.toString())).thenReturn(account);
        ownedBy(account);
    }

    @AfterEach
    void stop() {
        telemetry.stop(0);
    }

    @Test
    void anOwnedVariableOfTheNamedSourceIsAccepted() {
        assertThat(refusal(rule(), VERSION)).isNull();
    }

    @Test
    void anOrdinaryMetricNeedsNoVariable() {
        var rule = new AlertRule();
        rule.setMetric("temperature");
        assertThat(refusal(rule, null)).isNull();
    }

    @Test
    void theSelectorMustMatchTheRule() {
        var unit = rule();
        unit.setThresholdUnit("F");
        assertThat(refusal(unit, null)).isEqualTo(AlertFailure.VARIABLE_RULE_INVALID);
        var fleet = rule();
        fleet.setScopeType(AlertRuleScopeType.FLEET);
        assertThat(refusal(fleet, null)).isEqualTo(AlertFailure.VARIABLE_RULE_INVALID);
        var otherMetric = rule();
        otherMetric.setMetric("var_other");
        assertThat(refusal(otherMetric, null)).isEqualTo(AlertFailure.VARIABLE_RULE_INVALID);
    }

    @Test
    void anOldVersionIsRefused() {
        assertThat(refusal(rule(), VERSION + 1)).isEqualTo(AlertFailure.ALERT_RULE_CHANGED);
    }

    @Test
    void aDeviceOfAnotherAccountIsRefused() {
        ownedBy(UUID.randomUUID());
        assertThat(refusal(rule(), null)).isEqualTo(AlertFailure.VARIABLE_NOT_OWNED);
    }

    @Test
    void aDisabledVariableAcceptsOnlyADisabledRule() {
        enabled = false;
        assertThat(refusal(rule(), null)).isEqualTo(AlertFailure.VARIABLE_SOURCE_NOT_AVAILABLE);
        var paused = rule();
        paused.setEnabled(false);
        assertThat(refusal(paused, null)).isNull();
    }

    @Test
    void anUnreadableAnswerIsNotTakenAsAnAbsentVariable() {
        status = HttpStatus.INTERNAL_SERVER_ERROR;
        assertThat(refusal(rule(), null)).isEqualTo(AlertFailure.VARIABLE_METADATA_UNAVAILABLE);
    }

    private void ownedBy(UUID owner) {
        when(access.resolveDeviceRuleContext(any(), any())).thenReturn(
            new AlertAccessService.DeviceRuleContext(device, owner, null, null, null)
        );
    }

    private Object refusal(AlertRule rule, Integer expectedVersion) {
        try {
            validation.validate(rule, user.toString(), expectedVersion);
            return null;
        } catch (ApplicationFailure failure) {
            return failure.code();
        }
    }

    private AlertRule rule() {
        var rule = new AlertRule();
        rule.setAccountId(account);
        rule.setEnabled(true);
        rule.setMetric("var_" + variable.toString().replace("-", ""));
        rule.setScopeType(AlertRuleScopeType.DEVICE);
        rule.setScopeId(device);
        rule.setConditionType(AlertRuleConditionType.ABOVE_THRESHOLD);
        rule.setThreshold(BigDecimal.TEN);
        rule.setThresholdUnit("C");
        rule.setConfigJson(
            """
            {"expectedVersion":%d,"variable":{"variableId":"%s","dataSourceId":"%s","unit":"C",
             "maxLiveAgeSeconds":60}}
            """.formatted(VERSION, variable, source)
        );
        return rule;
    }
}
