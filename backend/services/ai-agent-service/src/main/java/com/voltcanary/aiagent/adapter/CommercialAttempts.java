package com.voltcanary.aiagent.adapter;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Usage;
import com.voltcanary.aiagent.orchestration.routing.AttemptLedger;
import com.voltcanary.aiagent.orchestration.routing.ModelAttemptOutcome;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Outcome;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.Commercial.Settlement;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.UsageDenied;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;

@RequiredArgsConstructor
public final class CommercialAttempts implements AttemptLedger {

    private final AttemptLedger local;
    private final CommercialClient usage;

    @Override
    public void accepted(Turn turn, String digest) {
        var operation = UUID.nameUUIDFromBytes(
            (turn.owner().userId() + ":" + turn.conversationId() + ":" + turn.turnId()).getBytes(
                StandardCharsets.UTF_8
            )
        );
        usage.require(
            new Request(turn.owner().accountId(), operation, Meter.TURN, 1, 0, 0, digest)
        );
    }

    @Override
    public void open(Turn turn, RoutingPolicy policy) {
        local.open(turn, policy);
    }

    @Override
    public long remainingCost(Turn turn) {
        return local.remainingCost(turn);
    }

    @Override
    public long remainingTimeMillis(Turn turn) {
        return local.remainingTimeMillis(turn);
    }

    @Override
    public void cancel(Turn turn) {
        local.cancel(turn);
    }

    @Override
    public Receipt reserve(Turn turn, Attempt attempt) {
        var receipt = local.reserve(turn, attempt);
        if (!receipt.newlyReserved()) {
            return receipt;
        }
        var route = attempt.route();
        try {
            long estimated = Math.addExact(route.size().inputTokens(), route.size().outputTokens());
            var request = new Request(
                turn.owner().accountId(),
                attempt.callId(),
                Meter.PROVIDER,
                1,
                estimated,
                route.costMicros(),
                attempt.requestDigest()
            );
            if (usage.require(request).replay()) {
                throw CommercialClient.conflict(Meter.PROVIDER);
            }
            return receipt;
        } catch (RuntimeException denied) {
            local.finish(turn, attempt.callId(), ModelAttemptOutcome.FAILED, null, null);
            throw denied;
        }
    }

    @Override
    public void abandon(Turn turn, UUID callId) {
        local.abandon(turn, callId);
        usage.settle(
            new Settlement(turn.owner().accountId(), callId, Outcome.CANCELLED, null, null, null)
        );
    }

    @Override
    public void finish(
        Turn turn,
        UUID callId,
        ModelAttemptOutcome outcome,
        Usage actual,
        String json
    ) {
        local.finish(turn, callId, outcome, actual, json);
        var result = switch (outcome) {
            case SUCCEEDED -> Outcome.SUCCESS;
            case FAILED -> Outcome.FAILED;
            case UNCERTAIN -> Outcome.UNKNOWN;
        };
        try {
            usage.settle(
                new Settlement(
                    turn.owner().accountId(),
                    callId,
                    result,
                    actual == null ? null : actual.inputTokens(),
                    actual == null ? null : actual.outputTokens(),
                    actual == null ? null : actual.costMicros()
                )
            );
        } catch (UsageDenied unavailable) {
            // The durable local receipt is final. The remote hold remains charged at its ceiling.
            LoggerFactory.getLogger(CommercialAttempts.class).warn(
                "Unsettled commercial attempt {}",
                callId
            );
        }
    }
}
