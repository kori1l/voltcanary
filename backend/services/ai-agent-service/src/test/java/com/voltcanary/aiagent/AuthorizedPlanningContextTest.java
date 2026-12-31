package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.port.DeviceIntegration;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.test.LanguageFixtures;
import com.voltcanary.common.web.JacksonRestClients;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AuthorizedPlanningContextTest {

    @Test
    void hslCapabilityRequiresBothTheEnabledFlagAndAnInstalledAdapter() {
        var properties = new AiAgentProperties();
        var connector = Mockito.mock(DeviceIntegration.class);
        Mockito.when(connector.provider()).thenReturn("HSL_HFP");
        var installed = new AuthorizedPlanningContext(
            properties,
            builder.clone(),
            guard,
            List.of(connector),
            new ObjectMapper()
        );
        var absent = new AuthorizedPlanningContext(
            properties,
            builder.clone(),
            guard,
            List.of(),
            new ObjectMapper()
        );
        properties.setDeviceSetupEnabled(false);
        assertThat(installed.hslSourceAvailable()).isFalse();
        properties.setDeviceSetupEnabled(true);
        assertThat(absent.hslSourceAvailable()).isFalse();
        assertThat(installed.hslSourceAvailable()).isTrue();
    }

    @Test
    void widgetDescriptorsRenewThroughTheirOwningCatalogueAndRejectChangedSettings() {
        var ref = new AuthorizedPlanningContext.ResourceRef(
            "widget-value",
            PlanningResourceKind.WIDGET_DESCRIPTOR,
            "value",
            Map.of("settings", List.of())
        );
        server
            .expect(requestTo("http://dashboards/dashboards/composition/widget-types"))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(
                withSuccess(
                    "[{\"type\":\"value\",\"capabilities\":{\"settings\":[]}}]",
                    MediaType.APPLICATION_JSON
                )
            );
        contexts().revalidate(List.of(ref, ref), "Bearer current");
        server.verify();
        server.reset();
        server
            .expect(requestTo("http://dashboards/dashboards/composition/widget-types"))
            .andRespond(
                withSuccess(
                    "[{\"type\":\"value\",\"capabilities\":{\"settings\":[{\"key\":\"changed\"}]}}]",
                    MediaType.APPLICATION_JSON
                )
            );
        assertThatThrownBy(() ->
            contexts().revalidate(List.of(ref), "Bearer current")
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.CONFLICT)
        );
        server.verify();
    }

    @Test
    void widgetDescriptorWithoutSettingsRenewsUntilItsOwnerAddsSettings() {
        var ref = new AuthorizedPlanningContext.ResourceRef(
            "widget-text",
            PlanningResourceKind.WIDGET_DESCRIPTOR,
            "text",
            Map.of()
        );
        for (String current : List.of("{}", "{\"settings\":null}")) {
            server
                .expect(requestTo("http://dashboards/dashboards/composition/widget-types"))
                .andRespond(
                    withSuccess(
                        "[{\"type\":\"text\",\"capabilities\":" + current + "}]",
                        MediaType.APPLICATION_JSON
                    )
                );
            contexts().revalidate(List.of(ref), "Bearer current");
            server.verify();
            server.reset();
        }
        server
            .expect(requestTo("http://dashboards/dashboards/composition/widget-types"))
            .andRespond(
                withSuccess(
                    "[{\"type\":\"text\",\"capabilities\":{\"settings\":[]}}]",
                    MediaType.APPLICATION_JSON
                )
            );
        assertThatThrownBy(() ->
            contexts().revalidate(List.of(ref), "Bearer current")
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.CONFLICT)
        );
    }

    @Test
    void metadataReferencesRevalidateTheirRealOwningDeviceAndSourceInsteadOfAnInventedResourceRoute() {
        var ref = new AuthorizedPlanningContext.ResourceRef(
            "data-ref",
            PlanningResourceKind.DASHBOARD_DATA,
            "choice-id",
            Map.of("deviceId", "owned", "sourceId", "source")
        );
        server
            .expect(requestTo("http://devices/devices/owned"))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server
            .expect(requestTo("http://devices/devices/owned/data-sources/source"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        contexts().revalidate(
            List.of(
                ref,
                ref,
                new AuthorizedPlanningContext.ResourceRef(
                    "device",
                    PlanningResourceKind.DEVICE,
                    "owned",
                    Map.of()
                ),
                new AuthorizedPlanningContext.ResourceRef(
                    "source",
                    PlanningResourceKind.SOURCE,
                    "source",
                    Map.of("deviceId", "owned")
                )
            ),
            "Bearer current"
        );
        server.verify();
        server.reset();
        server
            .expect(requestTo("http://devices/devices/owned"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() ->
            contexts().revalidate(List.of(ref), "Bearer current")
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.NOT_FOUND)
        );
        server.verify();
    }

    private final RestClient.Builder builder = JacksonRestClients.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final PlanningInputGuard guard = new PlanningInputGuard();
    private final AuthenticatedUser actor = new AuthenticatedUser(
        UUID.randomUUID(),
        "test@example.invalid",
        UserRole.USER
    );

    @Test
    void callerNamesAndAuthorityHintsNeverReplaceTheOwningCatalogueOrActualAccount() {
        UUID account = UUID.randomUUID();
        UUID location = UUID.randomUUID();
        expectScope(account);
        server
            .expect(requestTo("http://devices/device-types"))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(
                withSuccess(
                    LanguageFixtures.text(
                        "ai-agent-service-ru-fixtures",
                        "AuthorizedPlanningContextTest.sample1"
                    ),
                    MediaType.APPLICATION_JSON
                )
            );
        server
            .expect(requestTo("http://devices/locations"))
            .andRespond(
                withSuccess(
                    "[{\"id\":\"" +
                        location +
                        LanguageFixtures.text(
                            "ai-agent-service-ru-fixtures",
                            "AuthorizedPlanningContextTest.sample2"
                        ),
                    MediaType.APPLICATION_JSON
                )
            );
        var prepared = contexts().prepare(
            actor,
            "Bearer current",
            LanguageFixtures.text(
                "ai-agent-service-ru-fixtures",
                "AuthorizedPlanningContextTest.sample3"
            ),
            Map.of(
                "accountId",
                UUID.randomUUID().toString(),
                "role",
                "ADMIN",
                "names",
                Map.of("location", "forged")
            )
        );
        assertThat(prepared.scope().accountId()).isEqualTo(account).isNotEqualTo(actor.userId());
        assertThat(prepared.context().toString())
            .contains(
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "AuthorizedPlanningContextTest.sample4"
                ),
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "AuthorizedPlanningContextTest.sample5"
                )
            )
            .doesNotContain("forged", "ADMIN", "never-forward", "Bearer");
        assertThat(prepared.refs()).hasSize(2);
        assertThat(prepared.refs().getLast().resourceId()).isEqualTo(location.toString());
        assertThat(prepared.refs().getLast().ref()).isNotEqualTo(location.toString());
        server.verify();
    }

    @Test
    void foreignResourceAndMissingAccountFailBeforeProviderContextCanBeBuilt() {
        UUID foreign = UUID.randomUUID();
        expectScope(UUID.randomUUID());
        server
            .expect(requestTo("http://devices/devices/" + foreign))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() ->
            contexts().prepare(
                actor,
                "Bearer current",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "AuthorizedPlanningContextTest.sample6"
                ),
                Map.of("deviceId", foreign.toString())
            )
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.NOT_FOUND)
        );
        server.verify();
        server.reset();
        server
            .expect(requestTo("http://devices/accounts/current/scope"))
            .andRespond(withStatus(HttpStatus.CONFLICT));
        assertThatThrownBy(() ->
            contexts().prepare(
                actor,
                "Bearer current",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "AuthorizedPlanningContextTest.sample7"
                ),
                Map.of()
            )
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.getMessage()).isEqualTo("ACCOUNT_SETUP_REQUIRED")
        );
        server.verify();
    }

    @Test
    void recursiveCredentialAndTotalSizeChecksRunBeforeAnyDomainRequest() {
        assertThatThrownBy(() ->
            contexts().prepare(
                actor,
                "Bearer current",
                LanguageFixtures.text(
                    "ai-agent-service-ru-fixtures",
                    "AuthorizedPlanningContextTest.sample8"
                ),
                Map.of("nested", List.of(Map.of("sourceToken", "private")))
            )
        ).isInstanceOf(ApplicationFailure.class);
        assertThatThrownBy(() -> guard.validate("Bearer private", Map.of())).isInstanceOf(
            ApplicationFailure.class
        );
        assertThatThrownBy(() ->
            guard.inspect(
                List.of(
                    "x".repeat(8000),
                    "x".repeat(8000),
                    "x".repeat(8000),
                    "x".repeat(8000),
                    "x".repeat(8000)
                )
            )
        ).isInstanceOf(ApplicationFailure.class);
        assertThatThrownBy(() -> guard.inspect(Map.of("value", Double.NaN))).isInstanceOf(
            ApplicationFailure.class
        );
        server.verify();
    }

    private void expectScope(UUID account) {
        server
            .expect(requestTo("http://devices/accounts/current/scope"))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(
                withSuccess(
                    "{\"id\":\"" +
                        account +
                        "\",\"userId\":\"" +
                        actor.userId() +
                        "\",\"status\":\"ACTIVE\"}",
                    MediaType.APPLICATION_JSON
                )
            );
    }

    @Test
    void duplicateReviewUsesOnlyAuthorizedExactNamesAndNotLooseSearchMatches() {
        server
            .expect(requestTo("http://devices/devices?search=Exact&limit=100"))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(
                withSuccess(
                    "[{\"name\":\"Exact extra\"},{\"name\":\"exact\"}]",
                    MediaType.APPLICATION_JSON
                )
            );
        assertThat(contexts().hasDeviceName("Exact", "Bearer current")).isTrue();
        server.verify();
    }

    @Test
    void persistedCreationResultsRenewResourceAccessBeforeTheyAreDisclosed() {
        UUID id = UUID.randomUUID();
        server
            .expect(requestTo("http://devices/devices/" + id))
            .andExpect(header("Authorization", "Bearer current"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        var execution = new ExecutePlanResponse(
            UUID.randomUUID(),
            ReviewedPlanStatus.SUCCESS,
            List.of(
                new ActionExecutionResponse(
                    UUID.randomUUID(),
                    "CREATE_DEVICE",
                    ActionExecutionStatus.SUCCESS,
                    Map.of("deviceId", id.toString()),
                    null
                )
            )
        );
        assertThatThrownBy(() ->
            contexts().revalidateCreatedDevices(execution, "Bearer current")
        ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
            assertThat(error.kind()).isEqualTo(FailureKind.NOT_FOUND)
        );
        server.verify();
    }

    private AuthorizedPlanningContext contexts() {
        var properties = new AiAgentProperties();
        properties.getServices().setDeviceBaseUrl("http://devices");
        properties.getServices().setAlertBaseUrl("http://alerts");
        properties.getServices().setDashboardBaseUrl("http://dashboards");
        return new AuthorizedPlanningContext(
            properties,
            builder,
            guard,
            List.of(),
            new ObjectMapper()
        );
    }
}
