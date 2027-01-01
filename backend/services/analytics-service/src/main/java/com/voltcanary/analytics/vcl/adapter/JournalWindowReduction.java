package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.analytics.vcl.VclTimingPlan;
import com.voltcanary.analytics.vcl.VclWindowAggregateKernel;
import com.voltcanary.analytics.vcl.VclWindowPlan;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.RetainedWindowInput;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.WindowPreview;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Reads the retained observations of a journal cut and reduces them to the value of one window. */
@RequiredArgsConstructor
final class JournalWindowReduction {

    private static final int READ_PAGE_SIZE = 128;

    private final RuleJournalWindowBatch batch;

    RetainedWindowInput read(
        SourceCaptureSnapshot input,
        long encodedByteBudget,
        VclWindowPlan.Window range
    ) {
        if (
            encodedByteBudget <= 0 ||
            encodedByteBudget > RuleCompilationSnapshot.MAX_RETAINED_WINDOW_BYTES
        ) {
            throw new VclException("WINDOW_INPUT_BYTE_BUDGET_INVALID", "");
        }
        var pages = new ArrayList<VclObservationPage>();
        var eventIds = new HashSet<UUID>();
        String cutDigest = input.cutDigest();
        var fingerprints = new StringBuilder("RULE_JOURNAL_INPUT/1\n").append(cutDigest);
        if (range != null) {
            fingerprints
                .append('\n')
                .append(range.startInclusive())
                .append('\n')
                .append(range.endExclusive());
        }
        String after = input.generationStartCheckpoint();
        long remainingBytes = encodedByteBudget;
        VclObservationPage page;
        do {
            batch.owner.reauthorizeInputs();
            page =
                range == null
                    ? input.readPage(after, READ_PAGE_SIZE)
                    : input.readPage(
                          after,
                          READ_PAGE_SIZE,
                          range.startInclusive(),
                          range.endExclusive()
                      );
            int bytes = page.bytes().length;
            if (bytes > remainingBytes) {
                throw new VclException("WINDOW_INPUT_BYTE_BUDGET_EXCEEDED", "");
            }
            remainingBytes -= bytes;
            for (var observation : page.observations()) {
                if (!eventIds.add(UUID.fromString(observation.path("inputEventId").textValue()))) {
                    throw new VclException("WINDOW_INPUT_EVENT_DUPLICATE", "");
                }
                if (range != null && eventIds.size() > VclWindowAggregateKernel.MAX_INPUTS) {
                    throw new VclException("WINDOW_BATCH_INPUT_LIMIT", "");
                }
                fingerprints
                    .append('\n')
                    .append(VclCanonical.sha256(VclCanonical.encode(observation)));
            }
            pages.add(page);
            after = page.nextCheckpoint();
        } while (page.hasMore());
        if (range == null && eventIds.size() != input.retainedObservationCount()) {
            throw new VclException("WINDOW_INPUT_CHECKPOINT_MISMATCH", "");
        }
        batch.owner.reauthorizeInputs();
        return new RetainedWindowInput(
            cutDigest,
            VclCanonical.sha256(fingerprints.toString()),
            pages,
            eventIds.size(),
            encodedByteBudget - remainingBytes
        );
    }

    WindowPreview reduce(
        RetainedWindowInput retained,
        ScalarValue subject,
        VclWindowPlan.Window window,
        boolean lowerBound
    ) {
        var fingerprints = new StringBuilder("RULE_TYPED_AGGREGATE/1\n")
            .append(retained.inputDigest())
            .append('\n')
            .append(batch.compilation.accessScopeDigest())
            .append('\n')
            .append(VclCanonical.encode(subject.literal()));
        var rows = new ArrayList<VclWindowAggregateKernel.Input>();
        UUID subjectId = UUID.fromString(batch.subjectField);
        UUID valueId = batch.valueField == null ? null : UUID.fromString(batch.valueField);
        ScalarValue unresolved = null;
        for (var page : retained.pages()) {
            for (var event : page.observations()) {
                var at = Instant.parse(event.path("eventTime").textValue());
                if (!window.contains(at)) {
                    continue;
                }
                UUID id = UUID.fromString(event.path("inputEventId").textValue());
                var sample = RuleSustainedPreparation.sustainedSample(event, id, at);
                if (
                    batch.prepared == null && otherSubject(sample.fields().get(subjectId), subject)
                ) {
                    continue;
                }
                for (var row : JournalInputRows.expand(
                    batch.prepared,
                    batch.input.steps(),
                    sample,
                    1,
                    fingerprints,
                    batch.filters
                )) {
                    var identity = row.fields().get(subjectId);
                    boolean knownSubject =
                        identity != null &&
                        identity.status() == ScalarValue.Status.OK &&
                        !identity.isNull();
                    if (knownSubject && !subject.literal().equals(identity.literal())) {
                        continue;
                    }
                    String reason = unresolvedReason(row, knownSubject, sample);
                    if (reason != null) {
                        if (unresolved == null) {
                            unresolved = ScalarValue.unknown(reason, List.of(id));
                        }
                        continue;
                    }
                    rows.add(
                        new VclWindowAggregateKernel.Input(
                            id,
                            at,
                            valueId == null ? null : row.fields().get(valueId)
                        )
                    );
                }
            }
        }
        var context = new VclWindowAggregateKernel.Context(
            VclWindowAggregateKernel.VERSION,
            batch.plan.digest(),
            batch.compilation.accessScopeDigest(),
            window
        );
        var result = new VclWindowAggregateKernel().evaluate(
            batch.plan,
            context,
            rows,
            batch.compilation.accessScopeDigest()
        );
        if (!lowerBound && !result.isFailure() && unresolved != null) {
            result = unresolved;
        }
        if (batch.prepared != null) {
            batch.prepared.verifyManifests();
        }
        return new WindowPreview(VclCanonical.sha256(fingerprints.toString()), result);
    }

    private String unresolvedReason(
        VclIntervalUnionPlan.Row row,
        boolean knownSubject,
        VclSustainedPlan.Sample sample
    ) {
        if (row.eligibility() != null) {
            return "WINDOW_FILTER_UNKNOWN";
        }
        if (!knownSubject) {
            return "WINDOW_SUBJECT_UNKNOWN";
        }
        return batch.timing.classify(sample.at(), sample.recordedAt()) ==
            VclTimingPlan.Admission.QUARANTINED_FUTURE
            ? "WINDOW_FUTURE_OBSERVATION"
            : null;
    }

    private static boolean otherSubject(ScalarValue identity, ScalarValue subject) {
        return (
            identity != null &&
            identity.status() == ScalarValue.Status.OK &&
            !identity.isNull() &&
            !subject.literal().equals(identity.literal())
        );
    }
}
