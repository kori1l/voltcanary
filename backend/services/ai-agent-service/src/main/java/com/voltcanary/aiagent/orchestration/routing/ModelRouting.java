package com.voltcanary.aiagent.orchestration.routing;

import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Candidate;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.PriceSnapshot;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.RoutingPolicy;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.Usage;
import com.voltcanary.aiagent.orchestration.contract.ModelAttemptOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ModelCallPhase;
import com.voltcanary.aiagent.orchestration.contract.ModelOutputMode;
import com.voltcanary.aiagent.orchestration.contract.ModelRouteReason;
import com.voltcanary.aiagent.orchestration.contract.ModelRoutingMode;
import com.voltcanary.aiagent.orchestration.contract.RequestSizePrecision;
import com.voltcanary.aiagent.orchestration.contract.UnknownPriceBehavior;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import java.util.function.Function;

/** Pure policy: no natural-language routing and no provider-name rankings. */
public final class ModelRouting {

    private static final long MIN_OUTPUT_RESERVE_TOKENS = 1L;
    private static final long MIN_FRAMING_ALLOWANCE_TOKENS = 0L;
    private static final long MIN_TOKEN_USAGE = 0L;
    private static final long NO_CACHED_INPUT_TOKENS = 0L;
    private static final long NO_REASONING_TOKENS = 0L;
    private static final BigDecimal TOKENS_PER_PRICE_UNIT = BigDecimal.valueOf(1_000_000L);
    private static final int WHOLE_MICRO_COST_SCALE = 0;

    private ModelRouting() {}

    public static final class Stop extends RuntimeException {

        public Stop(String code) {
            super(code);
        }
    }

    /** Authorization and qualification come from server-owned configuration, never model output. */
    public interface Availability {
        boolean authorized(String providerId, String modelConfigId);
        boolean qualified(
            String qualificationId,
            String modelConfigId,
            String profileId,
            String intentId,
            ModelCallPhase phase
        );
        Set<ModelOutputMode> outputModes(String modelConfigId);
        PriceSnapshot price(String snapshotId);
    }

    public record Size(
        long inputTokens,
        long outputTokens,
        long bytes,
        RequestSizePrecision precision
    ) {}

    /** Same persisted JSON fields as a canonical candidate, with the ledger's independent output kind. */
    public record ReservedCandidate(
        String providerId,
        String modelConfigId,
        String qualificationId,
        Long contextWindow,
        Long maxInputTokens,
        Long maxOutputTokens,
        ModelAttemptOutputMode outputMode,
        String priceSnapshotId
    ) {
        static ReservedCandidate fromModelCall(Candidate value) {
            return new ReservedCandidate(
                value.providerId(),
                value.modelConfigId(),
                value.qualificationId(),
                value.contextWindow(),
                value.maxInputTokens(),
                value.maxOutputTokens(),
                ModelAttemptOutputMode.fromModelCall(value.outputMode()),
                value.priceSnapshotId()
            );
        }
    }

    public record Route(
        ReservedCandidate candidate,
        Size size,
        long costMicros,
        PriceSnapshot price,
        ModelRouteReason reason
    ) {
        public Route(
            Candidate candidate,
            Size size,
            long costMicros,
            PriceSnapshot price,
            ModelRouteReason reason
        ) {
            this(ReservedCandidate.fromModelCall(candidate), size, costMicros, price, reason);
        }
    }

    /** The serialized body MUST include instructions, schema, actual dialogue and all mandatory data.
     * UTF-8 bytes/token plus explicit provider framing allowance is a conservative estimate.
     * Output reserve includes reasoning once, not twice. No truncation happens here.
     */
    public static Size estimate(
        String serializedBody,
        long outputIncludingReasoning,
        long framingAllowance
    ) {
        if (
            serializedBody == null ||
            outputIncludingReasoning < MIN_OUTPUT_RESERVE_TOKENS ||
            framingAllowance < MIN_FRAMING_ALLOWANCE_TOKENS
        ) {
            throw new Stop("REQUEST_SIZE_INVALID");
        }
        long bytes = serializedBody.getBytes(StandardCharsets.UTF_8).length;
        return new Size(
            Math.addExact(bytes, framingAllowance),
            outputIncludingReasoning,
            bytes,
            RequestSizePrecision.ESTIMATED
        );
    }

    public static Route select(
        RoutingPolicy policy,
        String profileId,
        String intent,
        ModelCallPhase phase,
        Size size,
        Availability availability,
        long affordableMicros,
        String previousModel,
        Instant now
    ) {
        return select(
            policy,
            profileId,
            intent,
            phase,
            candidate -> size,
            availability,
            affordableMicros,
            previousModel,
            now
        );
    }

    public static Route select(
        RoutingPolicy policy,
        String profileId,
        String intent,
        ModelCallPhase phase,
        Function<Candidate, Size> sizes,
        Availability availability,
        long affordableMicros,
        String previousModel,
        Instant now
    ) {
        var profile = policy
            .profiles()
            .stream()
            .filter(
                item ->
                    item.profileId().equals(profileId) &&
                    item.phases().contains(phase) &&
                    (phase == ModelCallPhase.PLANNER || item.intentIds().contains(intent))
            )
            .findFirst()
            .orElseThrow(() -> new Stop("PROFILE_UNAVAILABLE"));
        var eligible = new ArrayList<Route>();
        String failure = "MODEL_UNAVAILABLE";
        for (var candidate : profile.candidates()) {
            if (
                policy.mode() == ModelRoutingMode.PINNED &&
                !candidate.modelConfigId().equals(policy.pinnedModelConfigId())
            ) {
                continue;
            }
            if (!availability.authorized(candidate.providerId(), candidate.modelConfigId())) {
                continue;
            }
            if (
                policy.mode() == ModelRoutingMode.AUTO &&
                !availability.qualified(
                    candidate.qualificationId(),
                    candidate.modelConfigId(),
                    profileId,
                    intent,
                    phase
                )
            ) {
                failure = "MODEL_UNQUALIFIED";
                continue;
            }
            if (
                previousModel != null &&
                !previousModel.equals(candidate.modelConfigId()) &&
                (policy.mode() == ModelRoutingMode.PINNED || !profile.allowEscalation())
            ) {
                continue;
            }
            if (
                !availability
                    .outputModes(candidate.modelConfigId())
                    .contains(candidate.outputMode())
            ) {
                failure = "OUTPUT_MODE_UNSUPPORTED";
                continue;
            }
            Size size = sizes.apply(candidate);
            if (
                size.inputTokens() > candidate.maxInputTokens() ||
                size.outputTokens() > candidate.maxOutputTokens() ||
                Math.addExact(size.inputTokens(), size.outputTokens()) > candidate.contextWindow()
            ) {
                failure = "CONTEXT_INSUFFICIENT";
                continue;
            }
            PriceSnapshot price = availability.price(candidate.priceSnapshotId());
            boolean priced = usable(price, candidate, policy.turnLimits().currency(), now);
            long cost;
            if (priced) {
                cost = cost(
                    price,
                    size.inputTokens(),
                    NO_CACHED_INPUT_TOKENS,
                    size.outputTokens(),
                    NO_REASONING_TOKENS
                );
            } else if (policy.unknownPriceBehavior() == UnknownPriceBehavior.RESERVED_UPPER_BOUND) {
                cost = policy.unknownCostUpperBoundMicros();
            } else {
                failure = "PRICE_UNAVAILABLE";
                continue;
            }
            if (!policy.turnLimits().currency().equals(policy.planLimits().currency())) {
                throw new Stop("CURRENCY_MISMATCH");
            }
            if (
                cost > affordableMicros ||
                cost > policy.turnLimits().maxCostMicros() ||
                cost > policy.planLimits().maxCostMicros()
            ) {
                failure = "NO_AFFORDABLE_MODEL";
                continue;
            }
            ModelRouteReason reason = ModelRouteReason.AUTO_LOWEST_RESERVED_COST;
            if (policy.mode() == ModelRoutingMode.PINNED) {
                reason = ModelRouteReason.PINNED_EXPLICIT;
            } else if (previousModel != null && !previousModel.equals(candidate.modelConfigId())) {
                reason = ModelRouteReason.AUTO_AUTHORIZED_ESCALATION;
            }
            eligible.add(new Route(candidate, size, cost, priced ? price : null, reason));
        }
        String stopCode = failure;
        return eligible
            .stream()
            .min(
                Comparator.comparingLong(Route::costMicros).thenComparing(route ->
                    route.candidate().modelConfigId()
                )
            )
            .orElseThrow(() -> new Stop(stopCode));
    }

    private static boolean usable(
        PriceSnapshot price,
        Candidate model,
        String currency,
        Instant now
    ) {
        return (
            price != null &&
            price.providerId().equals(model.providerId()) &&
            price.modelConfigId().equals(model.modelConfigId()) &&
            price.priceSnapshotId().equals(model.priceSnapshotId()) &&
            price.currency().equals(currency) &&
            !now.isBefore(Instant.parse(price.effectiveAt())) &&
            now.isBefore(Instant.parse(price.expiresAt()))
        );
    }

    public static long cost(
        PriceSnapshot price,
        long input,
        long cached,
        long output,
        long reasoning
    ) {
        if (
            input < MIN_TOKEN_USAGE ||
            cached < MIN_TOKEN_USAGE ||
            cached > input ||
            output < MIN_TOKEN_USAGE ||
            reasoning < MIN_TOKEN_USAGE ||
            (price.reasoningIncludedInOutput() && reasoning > output)
        ) {
            throw new Stop("USAGE_INVALID");
        }
        var rates = price.rates();
        long billableOutput = price.reasoningIncludedInOutput()
            ? output
            : Math.addExact(output, reasoning);
        var total = rates
            .inputMicrosPerMillion()
            .multiply(BigDecimal.valueOf(input - cached))
            .add(rates.cachedInputMicrosPerMillion().multiply(BigDecimal.valueOf(cached)))
            .add(rates.outputMicrosPerMillion().multiply(BigDecimal.valueOf(billableOutput)))
            .divide(TOKENS_PER_PRICE_UNIT)
            .add(rates.additionalMicrosPerCall());
        return total.setScale(WHOLE_MICRO_COST_SCALE, RoundingMode.CEILING).longValueExact();
    }

    public static Usage reconcile(PriceSnapshot price, Usage usage) {
        if (
            usage == null ||
            usage.inputTokens() == null ||
            usage.outputTokens() == null ||
            usage.cachedInputTokens() == null ||
            usage.reasoningTokens() == null
        ) {
            return null;
        }
        long cost = cost(
            price,
            usage.inputTokens(),
            usage.cachedInputTokens(),
            usage.outputTokens(),
            usage.reasoningTokens()
        );
        return new Usage(
            usage.inputTokens(),
            usage.cachedInputTokens(),
            usage.outputTokens(),
            usage.reasoningTokens(),
            cost
        );
    }
}
