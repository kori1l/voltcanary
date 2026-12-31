package com.voltcanary.aiagent.orchestration.plan;

import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.conflict;
import static com.voltcanary.aiagent.orchestration.plan.IntentPlans.reject;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.PlanStatus;
import com.voltcanary.aiagent.port.AssistantTraceRecorder;
import com.voltcanary.aiagent.trace.AssistantTrace;
import com.voltcanary.common.business.failure.FailureKind;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/** Stores the progress and the result of a turn while it still owns its plan. */
@RequiredArgsConstructor
final class IntentTurnJournal {

    private final IntentPlanStore store;
    private final AgentGraphRunner runner;
    private final AssistantTraceRecorder traces;

    AssistantTrace.Session trace(IntentTurn turn) {
        return AssistantTrace.open(traces, turn.correlation());
    }

    IntentPlans.ModelInput input(IntentTurn turn, Map<String, JsonNode> resolved) {
        return new IntentPlans.ModelInput(
            turn.token,
            turn.state,
            resolved,
            store.latestInput(turn.session.owner(), turn.state.planId())
        );
    }

    AgentGraphRunner.Persistence checkpoints(IntentTurn turn) {
        return new AgentGraphRunner.Persistence() {
            @Override
            public Optional<AgentGraphRunner.Checkpoint> load() {
                var saved = turn.state.execution();
                if (!turn.token.requestId().toString().equals(saved.requestId())) {
                    return Optional.empty();
                }
                return Optional.of(
                    new AgentGraphRunner.Checkpoint(
                        saved.checkpointId(),
                        saved.node(),
                        saved.next(),
                        saved.values()
                    )
                );
            }

            @Override
            public void save(AgentGraphRunner.Checkpoint position) {
                ensureCurrent(turn);
                turn.state = turn.state.execution(
                    new IntentPlans.GraphExecution(
                        runner.engine(),
                        runner.version(),
                        turn.token.requestId().toString(),
                        position.id(),
                        position.node(),
                        position.next(),
                        position.values()
                    )
                );
                if (position.next().equals(AgentGraphRunner.END)) {
                    finish(turn, turn.reply);
                } else {
                    checkpoint(turn);
                }
            }
        };
    }

    void ensureCurrent(IntentTurn turn) {
        var state = store.read(turn.session.owner(), turn.state.planId());
        if (state.revision() != turn.token.revision() || state.status() == PlanStatus.CANCELLED) {
            throw conflict("LATE_OR_CANCELLED_MODEL_RESULT");
        }
    }

    private void checkpoint(IntentTurn turn) {
        turn.state = store.commit(turn.token, turn.state, null, false);
        turn.token = token(turn.token, turn.state.revision());
    }

    private void finish(IntentTurn turn, String reply) {
        if (reply == null) {
            throw reject("GRAPH_REPLY_MISSING");
        }
        turn.state = store.commit(turn.token, turn.state, reply, true);
        turn.finished = true;
    }

    void fail(IntentTurn turn, RuntimeException failure) {
        if (turn.finished) {
            throw failure;
        }
        if (
            failure instanceof IntentPlans.Rejected rejected &&
            rejected.kind() == FailureKind.CONFLICT
        ) {
            var current = store.read(turn.session.owner(), turn.state.planId());
            if (current.revision() == turn.token.revision()) {
                turn.state = store.commit(
                    turn.token,
                    current,
                    AssistantMessages.REQUEST_REJECTED_STATE_OR_CONFIRMATION_CHANGED.text(),
                    true
                );
            } else {
                turn.state = current;
            }
            throw rejected;
        }
        var resolved = IntentPreparationFailures.resolve(
            turn.token,
            turn.state,
            turn.selectedStep,
            failure,
            traces,
            turn.correlation()
        );
        turn.state = resolved.state();
        finish(turn, resolved.reply());
    }

    private static IntentPlans.Token token(IntentPlans.Token old, long revision) {
        return new IntentPlans.Token(
            old.owner(),
            old.conversationId(),
            old.planId(),
            old.requestId(),
            old.messageId(),
            revision,
            old.primaryCallId(),
            old.replanCallId(),
            old.message(),
            old.answeredQuestion()
        );
    }
}
