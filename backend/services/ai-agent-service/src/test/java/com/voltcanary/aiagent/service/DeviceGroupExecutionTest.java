package com.voltcanary.aiagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.audit.AuditLogger;
import com.voltcanary.aiagent.config.ToolExecutorFixture;
import com.voltcanary.aiagent.domain.AiAgentFailure;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.settings.AiAgentProperties;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureKind;
import com.voltcanary.common.security.UserRole;
import com.voltcanary.common.web.Commercial;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.common.web.UsageDenied;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class DeviceGroupExecutionTest {

    private static final String TOKEN = "Bearer owner";
    private static final String CREATE = "http://devices/devices";
    private static final String LOOKUP = "http://devices/devices/creation-receipts/lookup";

    private final AuthenticatedUser actor = new AuthenticatedUser(
        UUID.randomUUID(),
        "owner@example.invalid",
        UserRole.USER
    );
    private final AuthorizedPlanningContext.Scope scope = new AuthorizedPlanningContext.Scope(
        actor.userId(),
        UUID.randomUUID()
    );
    private final AuthorizedPlanningContext contexts = mock(AuthorizedPlanningContext.class);
    private final CommercialClient commercial = mock(CommercialClient.class);
    private final AgentPlan plan = new AgentPlan(
        UUID.randomUUID(),
        actor.userId(),
        "Add the list",
        "Review",
        "Three devices",
        List.of(),
        Stream.of("Room 1", "Room 2", "Room 3").map(DeviceGroupExecutionTest::row).toList(),
        Instant.now()
    );
    private MockRestServiceServer owner;
    private AiAgentOrchestrator orchestrator;

    private static AgentAction row(String name) {
        return new AgentAction(
            UUID.randomUUID(),
            AgentTool.CREATE_DEVICE,
            name,
            name,
            true,
            Map.of("name", name, "type", "FRIDGE")
        );
    }

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @BeforeEach
    void reviewedGroup() {
        RequestContextHolder.setRequestAttributes(
            new ServletRequestAttributes(new MockHttpServletRequest())
        );
        var source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "sa",
            ""
        );
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("create domain if not exists timestamptz as timestamp with time zone");
        new ResourceDatabasePopulator(
            new ClassPathResource("db/migration/V002__durable_reviewed_plans.sql")
        ).execute(source);
        var store = new JdbcPlanStore(
            jdbc,
            JsonMapper.builder().findAndAddModules().build(),
            new AiTaskProperties(),
            Clock.systemUTC()
        );
        store.save(plan, new AuthorizedPlanningContext.Prepared(scope, Map.of(), List.of()));

        var builder = JacksonRestClients.builder();
        owner = MockRestServiceServer.bindTo(builder).build();
        var properties = new AiAgentProperties();
        properties.getServices().setDeviceBaseUrl("http://devices");
        var executor = ToolExecutorFixture.executor(
            builder,
            properties,
            new DeviceSetupExecutor(builder, properties, List.of())
        );
        when(contexts.scope(actor, TOKEN)).thenReturn(scope);
        when(commercial.require(any())).thenReturn(
            new Commercial.Permit(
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
            )
        );
        orchestrator = new AiAgentOrchestrator(
            mock(CreationTaskPlanning.class),
            store,
            mock(AuditLogger.class),
            contexts,
            mock(PlanClarifications.class),
            new ReviewedActionExecution(
                store,
                executor,
                mock(AuditLogger.class),
                contexts,
                new CreationReconciliation(executor),
                commercial,
                Clock.systemUTC()
            )
        );
    }

    @Test
    void rejectedRowDoesNotHideLaterRowsAndOnlyThatRowIsRetried() {
        expect(CREATE, 0, created("a"));
        expect(CREATE, 1, withBadRequest());
        expect(CREATE, 2, created("c"));
        var first = execute();
        assertThat(first.status()).isEqualTo(ReviewedPlanStatus.PARTIAL_SUCCESS);
        assertThat(statuses(first)).containsExactly(
            ActionExecutionStatus.SUCCESS,
            ActionExecutionStatus.FAILED,
            ActionExecutionStatus.SUCCESS
        );
        owner.verify();
        owner.reset();

        expect(CREATE, 1, created("b"));
        var retried = execute();
        assertThat(retried.status()).isEqualTo(ReviewedPlanStatus.SUCCESS);
        assertThat(ids(retried)).containsExactly("a", "b", "c");
        owner.verify();
        owner.reset();

        assertThat(ids(execute())).containsExactly("a", "b", "c");
        owner.verify();
    }

    @Test
    void uncertainRowStaysPendingUntilItsReceiptCanBeRead() {
        expect(CREATE, 0, created("a"));
        expect(CREATE, 1, withServiceUnavailable());
        var interrupted = execute();
        assertThat(interrupted.status()).isEqualTo(ReviewedPlanStatus.UNKNOWN);
        assertThat(statuses(interrupted)).containsExactly(
            ActionExecutionStatus.SUCCESS,
            ActionExecutionStatus.UNKNOWN,
            ActionExecutionStatus.READY
        );
        owner.verify();
        owner.reset();

        expect(LOOKUP, 1, withStatus(HttpStatus.FORBIDDEN));
        var unreadable = execute();
        assertThat(unreadable.status()).isEqualTo(ReviewedPlanStatus.UNKNOWN);
        assertThat(statuses(unreadable)).containsExactlyElementsOf(statuses(interrupted));
        owner.verify();
        owner.reset();

        expect(LOOKUP, 1, withNoContent());
        expect(CREATE, 1, created("b"));
        expect(CREATE, 2, created("c"));
        var recovered = execute();
        assertThat(recovered.status()).isEqualTo(ReviewedPlanStatus.SUCCESS);
        assertThat(ids(recovered)).containsExactly("a", "b", "c");
        owner.verify();
    }

    @Test
    void committedRowIsReadBackWithoutAnotherWrite() {
        expect(CREATE, 0, created("a"));
        expect(CREATE, 1, withServiceUnavailable());
        execute();
        owner.verify();
        owner.reset();

        expect(LOOKUP, 1, created("b"));
        expect(CREATE, 2, created("c"));
        assertThat(ids(execute())).containsExactly("a", "b", "c");
        owner.verify();
    }

    @Test
    void nothingIsWrittenWithoutTheExactCurrentApproval() {
        for (var approval : List.of(
            new Approval(false, null, null),
            new Approval(true, 2, null),
            new Approval(true, null, "digest of an earlier list")
        )) {
            assertThatThrownBy(() ->
                orchestrator.execute(
                    actor,
                    plan.id(),
                    approval.confirmed(),
                    TOKEN,
                    approval.version(),
                    approval.digest()
                )
            ).isInstanceOfSatisfying(ApplicationFailure.class, refused ->
                assertThat(refused.kind()).isEqualTo(FailureKind.CONFLICT)
            );
        }
        verifyNoInteractions(commercial);
        owner.verify();
    }

    @Test
    void lostPermissionAndExhaustedCapacityLeaveTheReviewUnstarted() {
        when(contexts.scope(actor, TOKEN)).thenThrow(
            AiAgentFailure.ACTIVE_ACCOUNT_REQUIRED.because("unavailable")
        );
        assertThatThrownBy(this::execute).isInstanceOf(ApplicationFailure.class);
        verifyNoInteractions(commercial);

        reset(contexts);
        when(contexts.scope(actor, TOKEN)).thenReturn(scope);
        var granted = commercial.require(null);
        reset(commercial);
        when(commercial.require(any()))
            .thenThrow(CommercialClient.conflict(Commercial.Meter.DEVICE))
            .thenReturn(granted);
        assertThatThrownBy(this::execute).isInstanceOf(UsageDenied.class);
        owner.verify();
        owner.reset();

        expect(CREATE, 0, created("a"));
        expect(CREATE, 1, created("b"));
        expect(CREATE, 2, created("c"));
        assertThat(ids(execute())).containsExactly("a", "b", "c");
        owner.verify();
    }

    private record Approval(boolean confirmed, Integer version, String digest) {}

    private ExecutePlanResponse execute() {
        return orchestrator.execute(actor, plan.id(), true, TOKEN, null, null);
    }

    private void expect(String uri, int index, ResponseCreator response) {
        var row = plan.actions().get(index);
        owner
            .expect(requestTo(uri))
            .andExpect(
                header("Idempotency-Key", PlanStore.actionKey(scope, plan.id(), 1, row.id()))
            )
            .andExpect(jsonPath("$.name").value(row.title()))
            .andRespond(response);
    }

    private static ResponseCreator created(String id) {
        return withSuccess("{\"id\":\"" + id + "\"}", MediaType.APPLICATION_JSON);
    }

    private static List<ActionExecutionStatus> statuses(ExecutePlanResponse response) {
        return response.actions().stream().map(ActionExecutionResponse::status).toList();
    }

    private static List<Object> ids(ExecutePlanResponse response) {
        return response
            .actions()
            .stream()
            .map(action -> action.result().get("deviceId"))
            .toList();
    }
}
