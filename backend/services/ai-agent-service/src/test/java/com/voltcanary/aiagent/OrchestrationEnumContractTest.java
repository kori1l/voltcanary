package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.DashboardTaskSummary;
import com.voltcanary.aiagent.dto.PlanResponseExecutionStatus;
import com.voltcanary.aiagent.model.ActionExecutionStatus;
import com.voltcanary.aiagent.model.PlanningStatus;
import com.voltcanary.aiagent.model.ReviewedPlanStatus;
import com.voltcanary.aiagent.orchestration.contract.BudgetStatus;
import com.voltcanary.aiagent.orchestration.contract.ControlAction;
import com.voltcanary.aiagent.orchestration.contract.GoalDisposition;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptStatus;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.orchestration.contract.RefinementChangeKind;
import com.voltcanary.aiagent.orchestration.contract.RefinementOutcomeType;
import com.voltcanary.aiagent.orchestration.contract.StepStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OrchestrationEnumContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    static Stream<Arguments> protocolSets() {
        return Stream.of(
            Arguments.of(PlanStatus.class, "/$defs/planState/properties/status/enum"),
            Arguments.of(StepStatus.class, "/$defs/stepState/properties/status/enum"),
            Arguments.of(GoalDisposition.class, "/$defs/goal/properties/disposition/enum"),
            Arguments.of(ControlAction.class, "/$defs/controlRequest/properties/action/enum"),
            Arguments.of(
                RefinementOutcomeType.class,
                "/$defs/refinementOutcome/properties/type/enum"
            ),
            Arguments.of(
                RefinementChangeKind.class,
                "/$defs/refinementOutcome/properties/changes/items/properties/kind/enum"
            ),
            Arguments.of(BudgetStatus.class, "/$defs/budgetState/properties/status/enum"),
            Arguments.of(
                ModelAttemptStatus.class,
                "/$defs/budgetState/properties/attempts/items/properties/status/enum"
            )
        );
    }

    @ParameterizedTest
    @MethodSource("protocolSets")
    void matchesTheIndependentCanonicalSchema(
        Class<? extends Enum<?>> type,
        String pointer
    ) throws Exception {
        JsonNode schema;
        try (
            var input = getClass().getResourceAsStream(
                "/assistant-v2/ai-assistant-protocol.schema.json"
            )
        ) {
            schema = mapper.readTree(input);
        }
        var allowed = new ArrayList<String>();
        schema.at(pointer).forEach(value -> allowed.add(value.textValue()));
        assertThat(allowed).isNotEmpty();
        assertThat(type.getEnumConstants())
            .extracting(Enum::name)
            .containsExactlyInAnyOrderElementsOf(allowed);
        for (String value : allowed) {
            var parsed = mapper.readValue(mapper.writeValueAsString(value), type);
            assertThat(mapper.writeValueAsString(parsed)).isEqualTo(
                mapper.writeValueAsString(value)
            );
        }
    }

    static Stream<Arguments> invalidStates() {
        return Stream.of(
            PlanStatus.class,
            StepStatus.class,
            GoalDisposition.class,
            ControlAction.class,
            BudgetStatus.class,
            RefinementOutcomeType.class,
            RefinementChangeKind.class,
            ModelAttemptStatus.class,
            ActionExecutionStatus.class,
            ReviewedPlanStatus.class,
            PlanningStatus.class,
            PlanResponseExecutionStatus.class,
            DashboardTaskState.Status.class,
            DashboardTaskState.Provenance.class,
            DashboardTaskState.Disposition.class,
            DashboardTurn.Status.class,
            DashboardTaskSummary.Kind.class,
            DashboardTaskSummary.SelectionStatus.class
        ).flatMap(type ->
            Stream.of("0", "1", "true", "1.0", "\"UNSUPPORTED\"", "\"0\"").map(value ->
                Arguments.of(type, value)
            )
        );
    }

    @ParameterizedTest
    @MethodSource("invalidStates")
    void rejectsUnknownNamesAndNumericOrdinals(Class<?> type, String json) {
        assertThatThrownBy(() -> mapper.readValue(json, type)).isInstanceOf(
            JsonMappingException.class
        );
    }

    @Test
    void projectsBothResponseKindsWithoutMakingAQuestionExecutable() {
        assertThat(PlanResponseExecutionStatus.from(PlanStatus.WAITING_INPUT)).isEqualTo(
            PlanResponseExecutionStatus.WAITING_INPUT
        );
        assertThat(
            PlanResponseExecutionStatus.from(ReviewedPlanStatus.NEEDS_INPUT).reviewed()
        ).isEqualTo(ReviewedPlanStatus.NEEDS_INPUT);
        assertThatThrownBy(() ->
            PlanResponseExecutionStatus.from(PlanStatus.WAITING_INPUT).reviewed()
        ).isInstanceOf(IllegalStateException.class);
    }
}
