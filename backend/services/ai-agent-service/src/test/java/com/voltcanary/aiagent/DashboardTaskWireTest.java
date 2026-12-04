package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.aiagent.domain.DashboardTaskState;
import com.voltcanary.aiagent.domain.DashboardTurn;
import com.voltcanary.aiagent.dto.DashboardTaskSummary;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class DashboardTaskWireTest {

    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    static Stream<Arguments> vocabularies() {
        return Stream.of(
            Arguments.of(
                DashboardTaskState.Status.class,
                List.of("NEW", "PENDING", "READY", "NEEDS_INPUT", "FAILED")
            ),
            Arguments.of(DashboardTurn.Status.class, List.of("PENDING", "COMPLETED", "FAILED")),
            Arguments.of(
                DashboardTaskState.Provenance.class,
                List.of("USER_EXPLICIT", "USER_ACCEPTED_DEFAULT")
            ),
            Arguments.of(
                DashboardTaskState.Disposition.class,
                List.of("PENDING", "APPLIED", "FAILED", "SUPERSEDED")
            ),
            Arguments.of(DashboardTaskSummary.Kind.class, List.of("DASHBOARD")),
            Arguments.of(
                DashboardTaskSummary.SelectionStatus.class,
                List.of("UNVERIFIED", "AVAILABLE", "UNAVAILABLE")
            )
        );
    }

    @ParameterizedTest
    @MethodSource("vocabularies")
    void preservesEachIndependentWireVocabulary(
        Class<? extends Enum<?>> type,
        List<String> names
    ) throws Exception {
        assertThat(
            Stream.of(type.getEnumConstants()).map(Enum::name).toList()
        ).containsExactlyElementsOf(names);
        for (String name : names) {
            Object decoded = mapper.readValue(mapper.writeValueAsString(name), type);
            assertThat(mapper.readTree(mapper.writeValueAsString(decoded)).asText()).isEqualTo(
                name
            );
        }
    }

    @Test
    void readsTheStoredSnapshotAndKeepsItsExactPublicProjection() throws Exception {
        JsonNode fixture = fixture();
        var task = mapper.treeToValue(fixture.path("task"), DashboardTaskState.class);
        var turn = mapper.treeToValue(fixture.path("turn"), DashboardTurn.class);
        assertThat(turn.outcome()).isEqualTo(task);
        assertThat(turn.status()).isEqualTo(DashboardTurn.Status.COMPLETED);
        assertThat(mapper.readTree(mapper.writeValueAsString(task))).isEqualTo(
            fixture.path("task")
        );
        assertThat(mapper.readTree(mapper.writeValueAsString(turn))).isEqualTo(
            fixture.path("turn")
        );
        assertThat(
            mapper.readTree(mapper.writeValueAsString(DashboardTaskSummary.of(task)))
        ).isEqualTo(fixture.path("summary"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "1", "true", "1.0", "\"UNSUPPORTED\"", "null" })
    void rejectsInvalidStateInThePersistedTaskAndTurn(String invalid) throws Exception {
        var task = fixture().path("task").deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) task).set(
            "status",
            mapper.readTree(invalid)
        );
        assertThatThrownBy(() -> mapper.treeToValue(task, DashboardTaskState.class)).isInstanceOf(
            JsonMappingException.class
        );
        var turn = fixture().path("turn").deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) turn).set(
            "status",
            mapper.readTree(invalid)
        );
        assertThatThrownBy(() -> mapper.treeToValue(turn, DashboardTurn.class)).isInstanceOf(
            JsonMappingException.class
        );
    }

    private JsonNode fixture() throws Exception {
        try (var input = getClass().getResourceAsStream("/dashboard-task-wire.json")) {
            return mapper.readTree(input);
        }
    }
}
