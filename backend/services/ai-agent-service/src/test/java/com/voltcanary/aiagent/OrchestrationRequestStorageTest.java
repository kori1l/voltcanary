package com.voltcanary.aiagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.aiagent.orchestration.plan.IntentPlans;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestKind;
import com.voltcanary.aiagent.orchestration.plan.OrchestrationRequestStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Exercises the migrated JDBC request boundary, including its persisted framing and replay. */
class OrchestrationRequestStorageTest {

    private static final String ORIGINAL_REQUEST = "{}";
    private static final String ORIGINAL_TURN_DIGEST =
        "e4ec006038a6239fc1ee7cc73a65cc864c25f681f78949c96f97778b0dcd3e84";

    @Test
    void claimAndReplayPreserveDigestMessageAndSeparateRequestStates() throws Exception {
        var f = new IntentScenarioSupport();
        var fixture = CollaborationStoreTest.fixture(f, ORIGINAL_REQUEST);
        var token = fixture.turn();
        assertThat(
            f.jdbc.queryForMap(
                "select request_kind,payload_digest,status from ai_orchestration_requests where request_id=?",
                token.requestId()
            )
        )
            .containsEntry("request_kind", "TURN")
            .containsEntry("payload_digest", ORIGINAL_TURN_DIGEST)
            .containsEntry("status", "PENDING");
        assertThat(
            f.jdbc.queryForMap(
                "select role,kind,outcome from ai_conversation_messages where id=?",
                token.messageId()
            )
        )
            .containsEntry("role", "user")
            .containsEntry("kind", "INPUT")
            .containsEntry("outcome", "PENDING");
        var state = f.store.read(token.owner(), token.planId());
        var pending = f.store.begin(
            token.owner(),
            state,
            token.requestId(),
            state.revision(),
            OrchestrationRequestKind.TURN,
            ORIGINAL_REQUEST,
            "Describe requirements",
            false
        );
        assertThat(pending.claimed()).isFalse();
        assertThat(pending.requestStatus()).isEqualTo(OrchestrationRequestStatus.PENDING);
        var completed = f.store.commit(token, state, "Saved", true);
        var replay = f.store.begin(
            token.owner(),
            completed,
            token.requestId(),
            completed.revision(),
            OrchestrationRequestKind.TURN,
            ORIGINAL_REQUEST,
            "Describe requirements",
            false
        );
        assertThat(replay.claimed()).isFalse();
        assertThat(replay.requestStatus()).isEqualTo(OrchestrationRequestStatus.COMPLETED);
        assertThat(
            f.jdbc.queryForMap(
                "select role,kind,outcome from ai_conversation_messages where request_id=? and kind='REPLY'",
                token.requestId()
            )
        )
            .containsEntry("role", "assistant")
            .containsEntry("kind", "REPLY")
            .containsEntry("outcome", "ACTIVE");
        assertThat(
            f.jdbc.queryForObject(
                "select status from ai_conversation_requests where request_id=?",
                String.class,
                token.requestId()
            )
        ).isEqualTo("COMPLETED");
    }

    @Test
    void requestReplayRejectsChangedKindAndInvalidPersistedStatus() throws Exception {
        var f = new IntentScenarioSupport();
        var token = CollaborationStoreTest.fixture(f).turn();
        var state = f.store.read(token.owner(), token.planId());
        assertThatThrownBy(() ->
            f.store.begin(
                token.owner(),
                state,
                token.requestId(),
                state.revision(),
                OrchestrationRequestKind.CONTROL,
                ORIGINAL_REQUEST,
                "Describe requirements",
                false
            )
        )
            .isInstanceOf(IntentPlans.Rejected.class)
            .hasMessage("REQUEST_ID_CONFLICT");
        f.jdbc.update(
            "update ai_orchestration_requests set status=? where request_id=?",
            "FAILED",
            token.requestId()
        );
        assertThatThrownBy(() ->
            f.store.begin(
                token.owner(),
                state,
                token.requestId(),
                state.revision(),
                OrchestrationRequestKind.TURN,
                ORIGINAL_REQUEST,
                "Describe requirements",
                false
            )
        )
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid persisted OrchestrationRequestStatus");
    }

    @Test
    void readRejectsUnsupportedSchemaAndGraphShapeMismatch() throws Exception {
        var f = new IntentScenarioSupport();
        var token = CollaborationStoreTest.fixture(f).turn();
        f.jdbc.update(
            "update ai_orchestrations set schema_version=? where id=?",
            3,
            token.planId()
        );
        assertThatThrownBy(() -> f.store.read(token.owner(), token.planId()))
            .isInstanceOf(IntentPlans.Rejected.class)
            .hasMessage("UNSUPPORTED_PERSISTED_PLAN_SCHEMA");
        f.jdbc.update(
            "update ai_orchestrations set schema_version=? where id=?",
            2,
            token.planId()
        );
        assertThatThrownBy(() -> f.store.read(token.owner(), token.planId()))
            .isInstanceOf(IntentPlans.Rejected.class)
            .hasMessage("PERSISTED_GRAPH_SCHEMA_MISMATCH");
    }
}
