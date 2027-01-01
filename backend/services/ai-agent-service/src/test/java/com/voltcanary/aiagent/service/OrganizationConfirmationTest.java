package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.adapter.PrimaryOrchestrationJournal;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class OrganizationConfirmationTest {

    private static final String AUTHORIZATION = "Bearer fixture";
    private static final int REVIEW_VERSION = 1;

    @Test
    void revokedMembershipStopsConfirmationBeforePlanOrToolExecution() throws Exception {
        var actor = new AuthenticatedUser(
            UUID.randomUUID(),
            "installer@example.invalid",
            UserRole.USER
        );
        UUID workspace = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID review = UUID.randomUUID();
        var properties = new AiAgentProperties();
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var authority = new AuthorizedPlanningContext(
            properties,
            builder,
            new PlanningInputGuard(),
            List.of(),
            new ObjectMapper()
        );
        String path =
            properties.getServices().getDeviceBaseUrl() +
            "/workspaces/" +
            workspace +
            "/resource-accounts/organization";
        String binding = new ObjectMapper().writeValueAsString(
            Map.of(
                "accountId",
                account,
                "membership",
                Map.of("workspaceId", workspace, "userId", actor.userId())
            )
        );
        server
            .expect(requestTo(path))
            .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
            .andRespond(withSuccess(binding, MediaType.APPLICATION_JSON));
        server
            .expect(requestTo(path))
            .andExpect(header(HttpHeaders.AUTHORIZATION, AUTHORIZATION))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));
        var runtime = mock(PrimaryRuntime.class);
        var reviews = mock(AiAgentOrchestrator.class);
        var plans = mock(IntentPlanStore.class);
        var journal = mock(PrimaryOrchestrationJournal.class);
        var scope = new AuthorizedPlanningContext.Scope(actor.userId(), account);
        when(journal.review(scope, review)).thenReturn(
            Optional.of(new PrimaryOrchestrationJournal.Binding(UUID.randomUUID(), "device"))
        );
        var assistant = new PrimaryAssistant(
            runtime,
            journal,
            plans,
            null,
            reviews,
            null,
            null,
            authority,
            new ObjectMapper(),
            null,
            null,
            null
        );
        var request = new MockHttpServletRequest();
        request.addHeader(OrganizationSelection.HEADER, workspace.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThat(assistant.mapped(actor, review, AUTHORIZATION)).isTrue();
            assertThatThrownBy(() ->
                assistant.execute(actor, review, true, REVIEW_VERSION, "digest", AUTHORIZATION)
            ).isInstanceOfSatisfying(ApplicationFailure.class, error ->
                assertThat(error.kind()).isEqualTo(FailureKind.NOT_FOUND)
            );
            Mockito.verify(journal).review(scope, review);
            Mockito.verifyNoInteractions(runtime, reviews, plans);
            verifyNoMoreInteractions(journal);
            server.verify();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
