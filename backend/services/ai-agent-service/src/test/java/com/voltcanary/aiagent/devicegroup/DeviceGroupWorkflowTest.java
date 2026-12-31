package com.voltcanary.aiagent.devicegroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.voltcanary.aiagent.adapter.JdbcPlanStore;
import com.voltcanary.aiagent.dto.ActionExecutionResponse;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.AgentAction;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.context.ContextSources;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageKind;
import com.voltcanary.aiagent.orchestration.contract.DialogueMessageRole;
import com.voltcanary.aiagent.orchestration.contract.FocusOrigin;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanningResourceKind;
import com.voltcanary.aiagent.orchestration.contract.ProtocolValidator;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import com.voltcanary.aiagent.orchestration.plan.DeviceReviewBlocked;
import com.voltcanary.aiagent.orchestration.plan.IntentPlanStore;
import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationPorts;
import com.voltcanary.aiagent.orchestration.plan.StepPreparationFailure;
import com.voltcanary.aiagent.port.PlanStore;
import com.voltcanary.aiagent.port.PrimaryReviewBindings;
import com.voltcanary.aiagent.security.AuthenticatedUser;
import com.voltcanary.aiagent.service.AuthorizedPlanningContext;
import com.voltcanary.aiagent.service.PrimaryDomain;
import com.voltcanary.aiagent.settings.AiTaskProperties;
import com.voltcanary.common.security.UserRole;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Runs the frozen inventory case through real parsing, validation and review storage. */
class DeviceGroupWorkflowTest {

    private static final String TOKEN = "Bearer owner";
    private static final String STEP = "list";
    private static final String NO_EDITS = "[]";

    private final JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final AuthenticatedUser actor = new AuthenticatedUser(
        UUID.randomUUID(),
        "owner@example.invalid",
        UserRole.USER
    );
    private final AuthorizedPlanningContext.Scope scope = new AuthorizedPlanningContext.Scope(
        actor.userId(),
        UUID.randomUUID()
    );
    private final OrchestrationPorts.Session session = new OrchestrationPorts.Session(
        actor,
        scope,
        TOKEN
    );
    private final IntentPlanStore plans = mock(IntentPlanStore.class);
    private final AuthorizedPlanningContext authority = mock(AuthorizedPlanningContext.class);
    private final ContextSources.History history = mock(ContextSources.History.class);
    private final List<AssistantProtocol.DialogueMessagesItem> dialogue = new ArrayList<>();
    private JsonNode example;
    private PlanStore reviews;
    private DeviceGroupWorkflow workflow;

    @BeforeEach
    void savedReviews() throws Exception {
        for (var item : mapper
            .readTree(
                new ClassPathResource(
                    "evaluation/monitoring-onboarding-ru-v1.json"
                ).getInputStream()
            )
            .path("cases")) {
            if (item.path("id").asText().equals("MON-INVENTORY-01")) {
                example = item;
            }
        }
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
        reviews = new JdbcPlanStore(jdbc, mapper, new AiTaskProperties(), Clock.systemUTC());
        when(plans.request(any(), any(), any())).thenReturn("{}");
        when(history.recent(any(), any(), anyLong(), anyInt())).thenAnswer(call ->
            List.copyOf(dialogue)
        );
        when(authority.existingDevices(any(), any(), any())).thenReturn(List.of());
        when(authority.prepare(any(), any(), any(), any())).thenReturn(
            new AuthorizedPlanningContext.Prepared(
                scope,
                Map.of(),
                List.of(
                    new AuthorizedPlanningContext.ResourceRef(
                        "type-1",
                        PlanningResourceKind.TYPE,
                        example.path("paste").asText().split(";")[2],
                        Map.of()
                    )
                )
            )
        );
        workflow = new DeviceGroupWorkflow(
            mapper,
            new ProtocolValidator(mapper),
            plans,
            reviews,
            authority,
            history,
            mock(PrimaryReviewBindings.class),
            Clock.systemUTC()
        );
    }

    @Test
    void correctsTheFrozenListAndSupersedesTheFirstReview() throws Exception {
        var first = prepare(paste(), null, columns(), NO_EDITS);
        var firstReview = reviews.find(first.review().reviewId(), scope);
        assertThat(firstReview.plan().actions()).extracting(AgentAction::title).hasSize(1);
        assertThat(firstReview.plan().explanation().lines()).hasSize(3);

        var turn = example.at("/turns/1").asText();
        var correction = example.at("/corrections/0");
        var context = workflow.context(input(turn, first.review().reviewId()), session);
        assertThat(context.data().at("/context/currentRows/1/issues/0").asText()).isEqualTo(
            DeviceGroupIssue.MISSING_ENDPOINT.name()
        );
        assertThat(context.data().at("/context/currentRows/2/issues/0").asText()).isEqualTo(
            DeviceGroupIssue.DUPLICATE_ROW.name()
        );

        var second = prepare(
            turn,
            first.review().reviewId(),
            "null",
            "[" +
                edit(
                    "SET",
                    correction.path("row").asInt(),
                    "endpoint",
                    correction.path("endpoint").asText()
                ) +
                "," +
                edit("OMIT", example.at("/omitRows/0").asInt(), null, null) +
                "]"
        );
        var actions = reviews.find(second.review().reviewId(), scope).plan().actions();
        assertThat(actions).hasSize(example.path("requestedDeviceCapacity").asInt());
        assertThat(second.review().actions()).containsExactlyElementsOf(
            actions.stream().map(AgentAction::id).toList()
        );
        assertThat(actions)
            .extracting(action ->
                mapper.valueToTree(action.parameters()).at("/source/externalId").asText()
            )
            .containsExactly(
                example.at("/expectedDevices/0/externalId").asText(),
                example.at("/expectedDevices/1/externalId").asText()
            );
        assertThat(
            mapper.valueToTree(actions.get(1).parameters()).at("/source/adapterConfig/url").asText()
        ).isEqualTo(correction.path("endpoint").asText());

        reviews.invalidate(first.review().reviewId(), scope);
        assertThat(reviews.find(first.review().reviewId(), scope).status()).isEqualTo(
            ReviewedPlanStatus.SUPERSEDED
        );
    }

    @Test
    void rejectsAValueTheUserNeverSupplied() throws Exception {
        var first = prepare(paste(), null, columns(), NO_EDITS);
        assertThatThrownBy(() ->
            prepare(
                example.at("/turns/1").asText(),
                first.review().reviewId(),
                "null",
                "[" + edit("SET", 2, "endpoint", "http://invented.invalid/read") + "]"
            )
        ).isInstanceOf(StepPreparationFailure.class);
    }

    @Test
    void asksForCorrectionsAndReadsTheEarlierListOnTheNextTurn() throws Exception {
        String incomplete =
            example.path("paste").asText().lines().skip(1).findFirst().orElseThrow() + "\n";
        assertThatThrownBy(() ->
            prepare(incomplete, null, columns(), NO_EDITS)
        ).isInstanceOfSatisfying(DeviceReviewBlocked.class, blocked ->
            assertThat(blocked.reason()).isEqualTo(
                DeviceReviewBlocked.Reason.DEVICE_LIST_NEEDS_CORRECTIONS
            )
        );
        dialogue.add(
            new AssistantProtocol.DialogueMessagesItem(
                UUID.randomUUID().toString(),
                1L,
                DialogueMessageRole.USER,
                DialogueMessageKind.INPUT,
                incomplete,
                null,
                null,
                null
            )
        );
        String endpoint = example.at("/corrections/0/endpoint").asText();
        var corrected = prepare(
            endpoint,
            null,
            columns(),
            "[" + edit("SET", 1, "endpoint", endpoint) + "]"
        );
        assertThat(corrected.review().actions()).hasSize(1);
    }

    @Test
    void followUpWithoutAnyListAsksForOne() {
        assertThatThrownBy(() ->
            prepare("Add my fridges", null, "null", NO_EDITS)
        ).isInstanceOfSatisfying(DeviceReviewBlocked.class, blocked ->
            assertThat(blocked.reason()).isEqualTo(DeviceReviewBlocked.Reason.DEVICE_LIST_REQUIRED)
        );
    }

    @Test
    void onlyConfirmedDevicesReachLaterDashboardAndRuleSteps() throws Exception {
        var review = prepare(paste(), null, columns(), NO_EDITS).review().reviewId();
        var corrected = prepare(
            example.at("/turns/1").asText(),
            review,
            "null",
            "[" +
                edit(
                    "SET",
                    example.at("/corrections/0/row").asInt(),
                    "endpoint",
                    example.at("/corrections/0/endpoint").asText()
                ) +
                "," +
                edit("OMIT", example.at("/omitRows/0").asInt(), null, null) +
                "]"
        )
            .review()
            .reviewId();
        var delegate = mock(PrimaryDomain.class);
        when(delegate.plannerChoices(any(), any())).thenReturn(List.of());
        var domain = new DeviceGroupPrimaryDomain(delegate, workflow, reviews, mapper);
        var next = input("Build a dashboard for them", corrected);
        assertThat(domain.plannerChoices(next, session))
            .extracting(AssistantProtocol.Choice::ref)
            .containsExactly(corrected.toString());

        var saved = reviews.find(corrected, scope);
        assertThat(reviews.claim(saved, scope, saved.version(), saved.digest())).isTrue();
        var rows = saved.plan().actions();
        String confirmed = UUID.randomUUID().toString();
        var results = List.of(
            new ActionExecutionResponse(
                rows.get(0).id(),
                rows.get(0).tool().name(),
                ActionExecutionStatus.SUCCESS,
                Map.of("deviceId", confirmed),
                null
            ),
            new ActionExecutionResponse(
                rows.get(1).id(),
                rows.get(1).tool().name(),
                ActionExecutionStatus.UNKNOWN,
                Map.of("deviceId", UUID.randomUUID().toString()),
                null
            )
        );
        results.forEach(result -> reviews.actionFinished(saved, scope, result));
        reviews.finish(
            saved,
            scope,
            new ExecutePlanResponse(corrected, ReviewedPlanStatus.UNKNOWN, results)
        );

        var choices = domain.plannerChoices(next, session);
        assertThat(choices).extracting(AssistantProtocol.Choice::ref).containsExactly(confirmed);
        assertThat(choices.getFirst().label()).isEqualTo(rows.getFirst().title());
    }

    private String paste() {
        return example.at("/turns/0").asText() + "\n" + example.path("paste").asText();
    }

    private String columns() {
        return example.path("columns").toString();
    }

    private static String edit(String kind, int row, String column, String value) {
        return "{\"kind\":\"%s\",\"row\":%d,\"column\":%s,\"value\":%s}".formatted(
            kind,
            row,
            column == null ? null : "\"" + column + "\"",
            value == null ? null : "\"" + value + "\""
        );
    }

    private OrchestrationPorts.Prepared prepare(
        String message,
        UUID review,
        String columns,
        String edits
    ) throws Exception {
        var payload = mapper.readTree(
            "{\"columns\":%s,\"hasHeader\":false,\"typeNames\":[],\"defaultType\":null,\"edits\":%s}".formatted(
                columns,
                edits
            )
        );
        return workflow.prepare(
            input(message, review),
            new AssistantProtocol.Command(
                DeviceGroupSkill.COMMAND_SCHEMA,
                DeviceGroupSkill.VERSION,
                payload
            ),
            session,
            null
        );
    }

    private IntentPlans.ModelInput input(String message, UUID review) {
        var step = new AssistantProtocol.StepState(
            STEP,
            DeviceGroupSkill.INTENT,
            DeviceGroupSkill.VERSION,
            DeviceGroupSkill.VERSION,
            1L,
            List.of(),
            List.of(),
            List.of(),
            StepStatus.PREPARING,
            null,
            null,
            null,
            List.of()
        );
        var state = new IntentPlans.State(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1L,
            PlanStatus.ACTIVE,
            List.of(step),
            List.of(),
            List.of(),
            null,
            new AssistantProtocol.Focus(
                null,
                null,
                review == null ? null : review.toString(),
                null,
                FocusOrigin.values()[0]
            ),
            Map.of(),
            Map.of(),
            Map.of(),
            "policy",
            "1",
            Instant.now().plusSeconds(60),
            List.of(),
            null
        );
        var token = new IntentPlans.Token(
            scope,
            state.conversationId(),
            state.planId(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            1L,
            UUID.randomUUID(),
            null,
            message,
            null
        );
        return new IntentPlans.ModelInput(
            token,
            state,
            Map.of(),
            new IntentPlans.SourceMessage(token.messageId(), message)
        );
    }
}
