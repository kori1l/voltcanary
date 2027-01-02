package com.voltcanary.alert;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.alert.access.AlertAccessService;
import com.voltcanary.alert.dto.AlertRuleResponse;
import com.voltcanary.alert.dto.AlertRuleTestResponse;
import com.voltcanary.common.events.alert.AlertRuleConditionType;
import com.voltcanary.common.events.alert.AlertRuleType;
import com.voltcanary.common.events.alert.RuleEvaluationStatus;
import com.voltcanary.common.events.analytics.ThresholdWindowEvent;
import com.voltcanary.common.test.SignedUserTokens;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@AutoConfigureTestRestTemplate
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.kafka.consume-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:alert-rule-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false",
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true",
        "app.alert.notifications.worker-enabled=false",
        "app.alert.reconciliation.enabled=false",
        "app.alert.authorization.enabled=false",
    }
)
class AlertRuleApiTest extends SignedUserTest {

    @MockitoSpyBean
    private AlertAccessService accountAccess;

    @BeforeEach
    void accountOwnership() {
        Mockito.doReturn(ACCOUNT_ID).when(accountAccess).ownAccount(USER_ID.toString());
        Mockito.doReturn(OTHER_ACCOUNT_ID)
            .when(accountAccess)
            .ownAccount(OTHER_ACCOUNT_ID.toString());
    }

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACCOUNT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER_ACCOUNT_ID = UUID.fromString(
        "33333333-3333-3333-3333-333333333333"
    );
    private static final UUID DEVICE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID OTHER_DEVICE_ID = UUID.fromString(
        "55555555-5555-5555-5555-555555555555"
    );

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void rulesAreFilteredBeforePagingAndRejectUnboundedPageSizes() {
        String metric = "paged_test_metric";
        var ids = new ArrayList<UUID>();
        for (int i = 0; i < 5; i++) {
            var request = new HashMap<>(ruleRequest("Paged rule " + i));
            request.put("metric", metric);
            var created = restTemplate.exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(ACCOUNT_ID, request),
                AlertRuleResponse.class
            );
            assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            ids.add(created.getBody().id());
        }
        var found = new HashSet<UUID>();
        for (int page = 0; page < 3; page++) {
            var response = restTemplate.exchange(
                "/alert-rules?metric=" + metric + "&page=" + page + "&size=2",
                HttpMethod.GET,
                entity(ACCOUNT_ID, null),
                AlertRuleResponse[].class
            );
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).hasSize(page < 2 ? 2 : 1);
            for (var rule : response.getBody()) {
                assertThat(found.add(rule.id())).isTrue();
            }
        }
        assertThat(found).containsExactlyInAnyOrderElementsOf(ids);
        var other = restTemplate.exchange(
            "/alert-rules?metric=" + metric + "&size=2",
            HttpMethod.GET,
            entity(OTHER_ACCOUNT_ID, null),
            AlertRuleResponse[].class
        );
        assertThat(other.getBody()).isEmpty();
        for (String bounds : List.of("size=101", "size=0", "page=-1")) {
            assertThat(
                restTemplate
                    .exchange(
                        "/alert-rules?" + bounds,
                        HttpMethod.GET,
                        entity(ACCOUNT_ID, null),
                        String.class
                    )
                    .getStatusCode()
            ).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void ruleCrudIsScopedByAccountAndCanBeTested() {
        ResponseEntity<AlertRuleResponse> createResponse = restTemplate.exchange(
            "/alert-rules",
            HttpMethod.POST,
            entity(ACCOUNT_ID, ruleRequest("Kitchen power spike")),
            AlertRuleResponse.class
        );

        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        AlertRuleResponse created = createResponse.getBody();
        assertThat(created).isNotNull();
        assertThat(created.accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(created.ruleType()).isEqualTo(AlertRuleType.POWER_SPIKE);
        assertThat(created.conditionType()).isEqualTo(AlertRuleConditionType.BASELINE_MULTIPLIER);
        assertThat(created.enabled()).isTrue();

        ResponseEntity<List<AlertRuleResponse>> listResponse = restTemplate.exchange(
            "/alert-rules",
            HttpMethod.GET,
            entity(ACCOUNT_ID, null),
            new ParameterizedTypeReference<>() {}
        );
        ResponseEntity<List<AlertRuleResponse>> otherAccountListResponse = restTemplate.exchange(
            "/alert-rules",
            HttpMethod.GET,
            entity(OTHER_ACCOUNT_ID, null),
            new ParameterizedTypeReference<>() {}
        );

        assertThat(listResponse.getBody()).extracting(AlertRuleResponse::id).contains(created.id());
        assertThat(otherAccountListResponse.getBody()).isEmpty();

        ResponseEntity<AlertRuleResponse> disableResponse = restTemplate.exchange(
            "/alert-rules/{id}/disable",
            HttpMethod.POST,
            entity(ACCOUNT_ID, null),
            AlertRuleResponse.class,
            created.id()
        );
        assertThat(disableResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disableResponse.getBody().enabled()).isFalse();
        assertThat(disableResponse.getBody().version()).isEqualTo(created.version() + 1);

        ResponseEntity<AlertRuleTestResponse> testResponse = restTemplate.exchange(
            "/alert-rules/test",
            HttpMethod.POST,
            entity(ACCOUNT_ID, Map.of("rule", ruleRequest("Preview rule"))),
            AlertRuleTestResponse.class
        );

        assertThat(testResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(testResponse.getBody().evaluationStatus()).isEqualTo(
            RuleEvaluationStatus.VALID_NOT_EVALUATED
        );
        assertThat(testResponse.getBody().previewTitle()).isEqualTo("Power spike detected");
    }

    @Test
    void closedRuleValuesRejectOrdinalsAndUnknownInputsOnCreateAndUpdate() {
        var created = restTemplate.exchange(
            "/alert-rules",
            HttpMethod.POST,
            entity(ACCOUNT_ID, ruleRequest("Enum contract")),
            AlertRuleResponse.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID id = created.getBody().id();
        for (String field : List.of("ruleType", "scopeType", "conditionType", "severity")) {
            for (Object invalid : List.of(0, 1, true, 1.5, "0", "UNSUPPORTED")) {
                var body = new HashMap<>(ruleRequest("Rejected enum request"));
                body.put(field, invalid);
                assertThat(
                    restTemplate
                        .exchange(
                            "/alert-rules",
                            HttpMethod.POST,
                            entity(ACCOUNT_ID, body),
                            String.class
                        )
                        .getStatusCode()
                )
                    .as("create %s=%s", field, invalid)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(
                    restTemplate
                        .exchange(
                            "/alert-rules/{id}",
                            HttpMethod.PUT,
                            entity(ACCOUNT_ID, body),
                            String.class,
                            id
                        )
                        .getStatusCode()
                )
                    .as("update %s=%s", field, invalid)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            }
        }
        var unchanged = restTemplate
            .exchange(
                "/alert-rules/{id}",
                HttpMethod.GET,
                entity(ACCOUNT_ID, null),
                AlertRuleResponse.class,
                id
            )
            .getBody();
        assertThat(unchanged.name()).isEqualTo("Enum contract");
        assertThat(unchanged.version()).isEqualTo(created.getBody().version());
    }

    @Test
    void ruleFiltersKeepAllSeparateFromDomainValuesAndValidateActualHttpBinding() {
        var body = new HashMap<>(ruleRequest("Filter vocabulary"));
        body.put("metric", "enum_filter_metric");
        var created = restTemplate
            .exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(ACCOUNT_ID, body),
                AlertRuleResponse.class
            )
            .getBody();
        for (String filter : List.of(
            "",
            "&ruleType=all&scopeType=ALL",
            "&ruleType=power_spike&scopeType=fleet"
        )) {
            var response = restTemplate.exchange(
                "/alert-rules?metric=enum_filter_metric" + filter,
                HttpMethod.GET,
                entity(ACCOUNT_ID, null),
                AlertRuleResponse[].class
            );
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody())
                .extracting(AlertRuleResponse::id)
                .containsExactly(created.id());
        }
        for (String field : List.of("ruleType", "scopeType")) {
            for (String invalid : List.of("0", "1", "UNSUPPORTED")) {
                assertThat(
                    restTemplate
                        .exchange(
                            "/alert-rules?" + field + "=" + invalid,
                            HttpMethod.GET,
                            entity(ACCOUNT_ID, null),
                            String.class
                        )
                        .getStatusCode()
                )
                    .as("filter %s=%s", field, invalid)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
            }
        }
    }

    @Test
    void thresholdConditionRequiresThreshold() {
        ResponseEntity<String> response = restTemplate.exchange(
            "/alert-rules",
            HttpMethod.POST,
            entity(
                ACCOUNT_ID,
                Map.of(
                    "name",
                    "Invalid threshold",
                    "ruleType",
                    "THRESHOLD",
                    "scopeType",
                    "FLEET",
                    "metric",
                    "activePowerW",
                    "conditionType",
                    "ABOVE_THRESHOLD",
                    "severity",
                    "WARNING"
                )
            ),
            String.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void effectiveRulesIncludeFleetAndMatchingDeviceRules() {
        AlertRuleResponse fleetRule = restTemplate
            .exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(ACCOUNT_ID, ruleRequest("Fleet effective rule")),
                AlertRuleResponse.class
            )
            .getBody();
        AlertRuleResponse deviceRule = restTemplate
            .exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(ACCOUNT_ID, deviceRuleRequest("Device effective rule", DEVICE_ID)),
                AlertRuleResponse.class
            )
            .getBody();
        AlertRuleResponse otherDeviceRule = restTemplate
            .exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(
                    ACCOUNT_ID,
                    deviceRuleRequest("Other device effective rule", OTHER_DEVICE_ID)
                ),
                AlertRuleResponse.class
            )
            .getBody();

        ResponseEntity<List<AlertRuleResponse>> response = restTemplate.exchange(
            "/alert-rules/effective?deviceId={deviceId}",
            HttpMethod.GET,
            entity(ACCOUNT_ID, null),
            new ParameterizedTypeReference<>() {},
            DEVICE_ID
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
            .extracting(AlertRuleResponse::id)
            .contains(fleetRule.id(), deviceRule.id())
            .doesNotContain(otherDeviceRule.id());
    }

    @Test
    void aReviewedVersionProtectsTheEditOfAnotherUser() {
        var created = restTemplate
            .exchange(
                "/alert-rules",
                HttpMethod.POST,
                entity(ACCOUNT_ID, ruleRequest("Reviewed " + UUID.randomUUID())),
                AlertRuleResponse.class
            )
            .getBody();
        Map<String, Object> renamed = Map.of(
            "name",
            "First " + created.id(),
            "expectedVersion",
            created.version()
        );
        Map<String, Object> late = Map.of(
            "name",
            "Second " + created.id(),
            "expectedVersion",
            created.version()
        );

        var first = update(created.id(), renamed);
        var second = update(created.id(), late);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(
            restTemplate
                .exchange(
                    "/alert-rules/{id}",
                    HttpMethod.GET,
                    entity(ACCOUNT_ID, null),
                    AlertRuleResponse.class,
                    created.id()
                )
                .getBody()
                .name()
        ).isEqualTo("First " + created.id());
    }

    private ResponseEntity<String> update(UUID rule, Map<String, Object> body) {
        return restTemplate.exchange(
            "/alert-rules/{id}",
            HttpMethod.PUT,
            entity(ACCOUNT_ID, body),
            String.class,
            rule
        );
    }

    @Test
    void repeatedCreationReturnsTheSameRuleAndDelayNeedsRecovery() {
        String key = UUID.randomUUID().toString();
        var request = new HashMap<>(deviceRuleRequest("Repeated " + key, DEVICE_ID));
        request.put("ruleType", AlertRuleType.THRESHOLD.name());
        request.put("conditionType", AlertRuleConditionType.ABOVE_THRESHOLD.name());
        request.put("threshold", 8);
        request.put(
            "config",
            Map.of(
                ThresholdWindowEvent.AUTO_RECOVERY,
                true,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                60
            )
        );
        var first = createWithKey(key, request);
        var second = createWithKey(key, request);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getBody().path("id")).isEqualTo(first.getBody().path("id"));
        var changed = new HashMap<>(request);
        changed.put("metric", "anotherMetric");
        assertThat(createWithKey(key, changed).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        for (var config : List.of(
            Map.of(ThresholdWindowEvent.OPENING_DELAY_SECONDS, 60),
            Map.of(
                ThresholdWindowEvent.AUTO_RECOVERY,
                true,
                ThresholdWindowEvent.OPENING_DELAY_SECONDS,
                ThresholdWindowEvent.MAX_OPENING_DELAY_SECONDS + 1
            )
        )) {
            var invalid = new HashMap<>(request);
            invalid.put("config", config);
            assertThat(
                createWithKey(UUID.randomUUID().toString(), invalid).getStatusCode()
            ).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    private ResponseEntity<JsonNode> createWithKey(String key, Map<String, Object> request) {
        var original = entity(ACCOUNT_ID, request);
        var headers = new HttpHeaders();
        headers.putAll(original.getHeaders());
        headers.set("Idempotency-Key", key);
        return restTemplate.exchange(
            "/alert-rules",
            HttpMethod.POST,
            new HttpEntity<>(original.getBody(), headers),
            JsonNode.class
        );
    }

    private Map<String, Object> ruleRequest(String name) {
        return Map.of(
            "name",
            name,
            "ruleType",
            "POWER_SPIKE",
            "enabled",
            true,
            "scopeType",
            "FLEET",
            "metric",
            "activePowerW",
            "conditionType",
            "BASELINE_MULTIPLIER",
            "baselineMultiplier",
            1.8,
            "severity",
            "WARNING",
            "cooldownSeconds",
            900,
            "deduplicationWindowSeconds",
            900
        );
    }

    private Map<String, Object> deviceRuleRequest(String name, UUID deviceId) {
        return Map.ofEntries(
            Map.entry("name", name),
            Map.entry("ruleType", "POWER_SPIKE"),
            Map.entry("enabled", true),
            Map.entry("scopeType", "DEVICE"),
            Map.entry("scopeId", deviceId),
            Map.entry("metric", "activePowerW"),
            Map.entry("conditionType", "BASELINE_MULTIPLIER"),
            Map.entry("baselineMultiplier", 1.8),
            Map.entry("severity", "WARNING"),
            Map.entry("cooldownSeconds", 900),
            Map.entry("deduplicationWindowSeconds", 900)
        );
    }

    private HttpEntity<Object> entity(UUID accountId, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(
            SignedUserTokens.create(
                OTHER_ACCOUNT_ID.equals(accountId) ? OTHER_ACCOUNT_ID : USER_ID,
                "actor@example.invalid",
                "USER"
            )
        );
        if (accountId != null) {
            headers.set("X-Account-Id", accountId.toString());
        }
        return new HttpEntity<>(body, headers);
    }
}
