package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.KeyedStateStore.State;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** One durable, historical window evaluation over a prepared rule and its retained input cut. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class DurableJournalWindow {

    private static final VclParser PARSER = new VclParser();
    static final String PROFILE = "vcl-durable-journal-window-3";
    private final KeyedStateStore store;
    private final JournalWindowSource source;
    private final JournalWindowIdentity identity;
    private final Recipe recipe;
    private final Instant due;
    private final JournalWindowDecision decision;
    private final JournalWindowCoverage coverage;
    /** Present when the window has to be final before it may propose an alert. */
    private final AlertIntent alertIntent;

    record AlertIntent(
        String bundleDigest,
        UUID grant,
        long grantEpoch,
        String grantDigest,
        UUID policy,
        String policyDigest,
        String severity
    ) {}

    record Recipe(
        String document,
        String nodeId,
        UUID binding,
        long schemaRevision,
        RuleStartCheckpoint.JournalCut cut,
        long membershipBudget,
        String subject,
        VclWindowPlan.Window window,
        UUID coverageProof
    ) {
        ObjectNode json() {
            return JsonNodeFactory.instance
                .objectNode()
                .put("document", document)
                .put("nodeId", nodeId)
                .put("binding", binding.toString())
                .put("schemaRevision", Long.toString(schemaRevision))
                .put("head", cut.head())
                .put("cutDigest", cut.digest())
                .put("membershipBudget", Long.toString(membershipBudget))
                .put("subject", subject)
                .put("start", window.startInclusive().toString())
                .put("end", window.endExclusive().toString())
                .put("coverageProof", coverageProof == null ? null : coverageProof.toString());
        }
    }

    public KeyedStateStore.Key key() {
        return identity.key();
    }

    public String pinsDigest() {
        return identity.pins();
    }

    public KeyedStateStore.Receipt stage(UUID holder, long byteBudget) {
        var key = identity.key();
        var pins = identity.pins();
        var evaluated = source.preview(byteBudget);
        var value = evaluated.localValue();
        var payload = JsonNodeFactory.instance
            .objectNode()
            .put("profile", PROFILE)
            .put("inputDigest", evaluated.inputDigest())
            .put("phase", JournalWindowPhase.STAGED.name())
            .put("status", value.status().name())
            .put("reason", value.reason());
        payload.set("literal", value.literal());
        payload.set("decision", decision.evaluate(value));
        payload.set("recipe", recipe.json());
        var evidence = payload.putArray("evidence");
        value.evidence().forEach(id -> evidence.add(id.toString()));
        State next = state(payload);
        source.authorize();
        store.register(key, pins, State.parse("{\"phase\":\"EMPTY\"}"));
        var receipt = store.inputReceipt(
            key,
            pins,
            KeyedStateStore.InputKind.OBSERVATION,
            identity.batch(),
            1
        );
        if (receipt.isPresent()) {
            if (!next.digest().equals(receipt.get().inputDigest())) {
                throw new VclException("KEY_INPUT_CONFLICT", "");
            }
            return new KeyedStateStore.Receipt(receipt.get().committedRevision(), true);
        }
        var lease = store.acquire(key, pins, holder);
        source.authorize();
        var timer = new KeyedStateStore.Timer(
            identity.timer(),
            KeyedStateStore.TimerKind.WINDOW_CLOSE,
            due,
            next
        );
        return source.commit(
            key,
            lease,
            new KeyedStateStore.Transition(
                identity.batch(),
                1,
                next.digest(),
                0,
                next,
                List.of(timer),
                null
            ),
            null
        );
    }

    public KeyedStateStore.OutputStatus consumeDue(UUID holder) {
        return consumeDue(holder, null);
    }

    private KeyedStateStore.OutputStatus consumeDue(
        UUID holder,
        KeyedStateStore.ScheduledTimer discovered
    ) {
        source.authorize();
        var key = identity.key();
        var pins = identity.pins();
        var timerId = identity.timer();
        var receipt = store.inputReceipt(key, pins, KeyedStateStore.InputKind.TIMER, timerId, 1);
        if (receipt.isPresent()) {
            return authorizedOutput();
        }
        var lease = store.acquire(key, pins, holder);
        if (
            store.inputReceipt(key, pins, KeyedStateStore.InputKind.TIMER, timerId, 1).isPresent()
        ) {
            return authorizedOutput();
        }
        var scheduled = scheduled(lease, discovered);
        var result = (ObjectNode) PARSER.readJson(
            lease.snapshot().state().payload().getBytes(StandardCharsets.UTF_8)
        );
        UUID selectedProof =
            recipe.coverageProof() == null && alertIntent != null
                ? source.discoverProof()
                : recipe.coverageProof();
        var proof = selectedProof == null ? null : source.coverage(selectedProof);
        boolean covered = proof != null && proof.coverage() == VclSourceCoverageStatus.COVERED;
        result.put("phase", JournalWindowPhase.MEASURED.name());
        JournalWindowCoverage.describe(result, selectedProof, proof);
        var candidate = covered ? coverage.pin(result, proof, alertIntent != null) : null;
        if (alertIntent != null) {
            candidate = finish(result, proof, candidate);
        }
        State next = state(result);
        result.remove("recipe");
        var outputs = outputs(result);
        source.authorize();
        if (covered && !proof.equals(source.coverage(selectedProof))) {
            throw new VclException("WINDOW_COVERAGE_CHANGED", "");
        }
        source.commit(
            key,
            lease,
            new KeyedStateStore.Transition(
                timerId,
                scheduled.stateRevision(),
                scheduled.timer().digest(),
                lease.snapshot().revision(),
                next,
                List.of(),
                new KeyedStateStore.TimerInput(timerId, scheduled.stateRevision()),
                outputs
            ),
            candidate
        );
        return authorizedOutput();
    }

    private KeyedStateStore.ScheduledTimer scheduled(
        KeyedStateStore.Lease lease,
        KeyedStateStore.ScheduledTimer discovered
    ) {
        var scheduled = lease
            .timers()
            .stream()
            .filter(timer -> timer.timer().id().equals(identity.timer()))
            .findFirst()
            .orElseThrow(() -> new VclException("WINDOW_TIMER_UNAVAILABLE", ""));
        if (discovered != null && !discovered.equals(scheduled)) {
            throw new VclException("WINDOW_TIMER_STATE_CHANGED", "");
        }
        var staged = lease.snapshot().state();
        if (!staged.equals(scheduled.timer().payload())) {
            throw new VclException("WINDOW_TIMER_STATE_CHANGED", "");
        }
        return scheduled;
    }

    /** Replaces the early measure by the one over the proven input. */
    private JdbcJournalWatermarks.Candidate finish(
        ObjectNode result,
        VclSourceCoverage proof,
        JdbcJournalWatermarks.Candidate candidate
    ) {
        if (
            candidate == null ||
            candidate.from().isAfter(recipe.window().startInclusive()) ||
            candidate.watermark().isBefore(recipe.window().endExclusive())
        ) {
            throw new VclException("WINDOW_FRONTIER_PENDING", "");
        }
        if (!proof.qualifiesEventTime()) {
            throw new VclException("WINDOW_EVENT_TIME_UNQUALIFIED", "");
        }
        var evaluated = source.finalInput(proof);
        var value = evaluated.value();
        result
            .put("finalized", true)
            .put("inputDigest", evaluated.inputDigest())
            .put("status", value.status().name())
            .put("reason", value.reason());
        result.set("literal", value.literal());
        result.set("decision", decision.evaluate(value));
        var evidence = result.putArray("evidence");
        value.evidence().forEach(id -> evidence.add(id.toString()));
        var pin = (ObjectNode) result.path("coveragePin");
        pin.remove("digest");
        pin.put("cutDigest", evaluated.cut().digest())
            .put("headCheckpoint", evaluated.cut().head())
            .put("eventTimeDigest", proof.eventTimeDigest());
        String evidenceDigest = VclCanonical.sha256(VclCanonical.encode(pin));
        pin.put("digest", evidenceDigest);
        return new JdbcJournalWatermarks.Candidate(
            candidate.scopeDigest(),
            candidate.from(),
            candidate.until(),
            candidate.watermark(),
            evidenceDigest,
            candidate.finalizing()
        );
    }

    private List<KeyedStateStore.Output> outputs(ObjectNode result) {
        State output = state(result);
        var outputs = new ArrayList<KeyedStateStore.Output>();
        outputs.add(
            new KeyedStateStore.Output(
                identity.measure(),
                KeyedStateStore.OutputKind.MEASURE,
                null,
                output
            )
        );
        if (alertIntent != null && JournalWindowAlert.raises(result)) {
            outputs.add(
                new JournalWindowAlert(identity, recipe, alertIntent).proposal(
                    output,
                    result.path("coveragePin")
                )
            );
        }
        return outputs;
    }

    /** A discovered timer is only a hint; the store still checks due time and lease on commit. */
    KeyedStateStore.OutputStatus consumeDiscovered(
        KeyedStateStore.DueTimer discovered,
        UUID holder
    ) {
        if (
            !identity.key().equals(discovered.key()) ||
            !identity.pins().equals(discovered.pinsDigest()) ||
            discovered.scheduled().timer().kind() != KeyedStateStore.TimerKind.WINDOW_CLOSE ||
            !identity.timer().equals(discovered.scheduled().timer().id()) ||
            discovered.scheduled().stateRevision() != 1
        ) {
            throw new VclException("WINDOW_TIMER_STATE_CHANGED", "");
        }
        return consumeDue(holder, discovered.scheduled());
    }

    static Recipe recipe(State state) {
        try {
            var root = PARSER.readJson(state.payload().getBytes(StandardCharsets.UTF_8));
            var value = root.path("recipe");
            if (
                !PROFILE.equals(root.path("profile").textValue()) ||
                !value.isObject() ||
                value.size() != 11
            ) {
                throw new IllegalArgumentException();
            }
            String proof = value.path("coverageProof").textValue();
            return new Recipe(
                value.path("document").textValue(),
                value.path("nodeId").textValue(),
                UUID.fromString(value.path("binding").textValue()),
                Long.parseLong(value.path("schemaRevision").textValue()),
                new RuleStartCheckpoint.JournalCut(
                    value.path("head").textValue(),
                    value.path("cutDigest").textValue()
                ),
                Long.parseLong(value.path("membershipBudget").textValue()),
                value.path("subject").textValue(),
                new VclWindowPlan.Window(
                    Instant.parse(value.path("start").textValue()),
                    Instant.parse(value.path("end").textValue())
                ),
                proof == null ? null : UUID.fromString(proof)
            );
        } catch (RuntimeException invalid) {
            throw new VclException("WINDOW_RECIPE_INVALID", "");
        }
    }

    private KeyedStateStore.OutputStatus authorizedOutput() {
        var output = store.inspectOutput(identity.key(), identity.pins(), identity.measure());
        source.authorize();
        return output;
    }

    private static State state(ObjectNode json) {
        return State.parse(VclCanonical.encode(json));
    }
}
