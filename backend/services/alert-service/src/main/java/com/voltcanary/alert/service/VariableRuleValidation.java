package com.voltcanary.alert.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.access.ConfigurationAccount;
import com.voltcanary.alert.config.AlertInternalProperties;
import com.voltcanary.alert.config.VariableRuleProperties;
import com.voltcanary.alert.domain.AlertFailure;
import com.voltcanary.alert.domain.AlertRule;
import com.voltcanary.alert.domain.AlertRulePolicy;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleScopeType;
import com.voltcanary.common.events.telemetry.VariableRuleSelector;
import com.voltcanary.common.security.OrganizationCapability;
import java.net.http.HttpClient;
import java.util.EnumSet;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class VariableRuleValidation {

    private final ObjectMapper mapper;
    private final AlertAccessService access;
    private final RestClient telemetry;
    private final String token;

    public VariableRuleValidation(
        ObjectMapper mapper,
        AlertAccessService access,
        VariableRuleProperties properties,
        AlertInternalProperties internal,
        RestClient.Builder builder
    ) {
        this.mapper = mapper;
        this.access = access;
        token = internal.getServiceToken();
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(AlertRulePolicy.METADATA_CONNECT_TIMEOUT).build()
        );
        factory.setReadTimeout(AlertRulePolicy.METADATA_READ_TIMEOUT);
        telemetry = builder
            .baseUrl(properties.getTelemetryServiceBaseUrl())
            .requestFactory(factory)
            .build();
    }

    public boolean applies(String metric, Map<String, Object> config) {
        return (
            (metric != null && metric.startsWith("var_")) ||
            (config != null && config.containsKey("variable"))
        );
    }

    public void validate(AlertRule rule, String userId, Integer expectedVersion) {
        Map<String, Object> config = config(rule);
        if (!applies(rule.getMetric(), config)) {
            return;
        }
        var selector = mapper.convertValue(config.get("variable"), VariableRuleSelector.class);
        requireSelector(rule, selector);
        if (expectedVersion != null) {
            requireVersion(config, expectedVersion);
        }
        requireOwnedDevice(rule, userId);
        requireAvailableSource(rule, selector);
    }

    private static void requireSelector(AlertRule rule, VariableRuleSelector selector) {
        if (
            selector == null ||
            selector.variableId() == null ||
            selector.dataSourceId() == null ||
            selector.unit() == null ||
            !("var_" + selector.variableId().toString().replace("-", "")).equals(
                rule.getMetric()
            ) ||
            rule.getScopeType() != AlertRuleScopeType.DEVICE ||
            rule.getScopeId() == null ||
            !EnumSet.of(
                AlertRuleConditionType.ABOVE_THRESHOLD,
                AlertRuleConditionType.BELOW_THRESHOLD
            ).contains(rule.getConditionType()) ||
            selector.maxLiveAgeSeconds() < 1 ||
            selector.maxLiveAgeSeconds() > AlertRulePolicy.MAX_VARIABLE_LIVE_AGE_SECONDS ||
            !selector
                .unit()
                .equals(rule.getThresholdUnit() == null ? "" : rule.getThresholdUnit()) ||
            rule.getThreshold() == null ||
            !Double.isFinite(rule.getThreshold().doubleValue())
        ) {
            throw new ApplicationFailure(
                AlertFailure.VARIABLE_RULE_INVALID,
                "Invalid source-bound variable rule"
            );
        }
    }

    private static void requireVersion(Map<String, Object> config, int expectedVersion) {
        Object value = config.get("expectedVersion");
        if (!(value instanceof Number number) || number.intValue() != expectedVersion) {
            throw new ApplicationFailure(
                AlertFailure.ALERT_RULE_CHANGED,
                "Variable rule changed; reload"
            );
        }
    }

    private void requireOwnedDevice(AlertRule rule, String userId) {
        UUID account = ConfigurationAccount.resolve(access, userId, OrganizationCapability.RULES);
        var device = access.resolveDeviceRuleContext(rule.getScopeId(), null);
        if (
            !account.equals(rule.getAccountId()) ||
            device == null ||
            !account.equals(device.accountId())
        ) {
            throw new ApplicationFailure(
                AlertFailure.VARIABLE_NOT_OWNED,
                "Owned variable resource required"
            );
        }
    }

    private void requireAvailableSource(AlertRule rule, VariableRuleSelector selector) {
        try {
            JsonNode descriptors = telemetry
                .get()
                .uri("/internal/telemetry/devices/{id}/variables", rule.getScopeId())
                .header("X-Internal-Service-Token", token)
                .retrieve()
                .body(JsonNode.class);
            if (descriptors != null && descriptors.isArray()) {
                for (JsonNode descriptor : descriptors) {
                    if (
                        selector
                            .variableId()
                            .toString()
                            .equals(descriptor.path("variableId").asText()) &&
                        selector
                            .dataSourceId()
                            .toString()
                            .equals(descriptor.path("dataSourceId").asText()) &&
                        selector.unit().equals(descriptor.path("unit").asText()) &&
                        (!rule.isEnabled() || descriptor.path("enabled").asBoolean())
                    ) {
                        return;
                    }
                }
            }
            throw new ApplicationFailure(
                AlertFailure.VARIABLE_SOURCE_NOT_AVAILABLE,
                "Variable source/unit is unavailable"
            );
        } catch (RestClientException failure) {
            throw new ApplicationFailure(
                AlertFailure.VARIABLE_METADATA_UNAVAILABLE,
                "Variable metadata unavailable"
            );
        }
    }

    public Map<String, Object> config(AlertRule rule) {
        try {
            return mapper.readValue(
                rule.getConfigJson() == null ? "{}" : rule.getConfigJson(),
                new TypeReference<Map<String, Object>>() {}
            );
        } catch (JsonProcessingException failure) {
            throw new IllegalArgumentException("Invalid rule configuration", failure);
        }
    }
}
