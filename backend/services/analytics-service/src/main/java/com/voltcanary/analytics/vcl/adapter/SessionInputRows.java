package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.KeyedStateStore;
import com.voltcanary.analytics.vcl.VclDurationWitnessKernel;
import com.voltcanary.analytics.vcl.VclJournalInputPlan;
import com.voltcanary.analytics.vcl.VclSessionAbsenceKernel;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationReadiness;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Sorts journal rows into the samples of one session and the rows that leave it undecided. */
final class SessionInputRows {

    private final VclSessionAbsenceKernel.Plan plan;
    private final KeyedStateStore.Key key;
    private final Instant coveredFrom;
    private final long closedAtCheckpoint;
    private final List<VclSessionAbsenceKernel.Sample> observations = new ArrayList<>();
    private final Set<UUID> eventIds = new HashSet<>();
    private UUID unresolvedIdentity;
    private UUID unresolvedFilter;
    private UUID correctionRequired;
    private long lastRelevantCheckpoint;

    SessionInputRows(
        VclSessionAbsenceKernel.Plan plan,
        KeyedStateStore.Key key,
        Instant coveredFrom,
        long closedAtCheckpoint
    ) {
        this.plan = plan;
        this.key = key;
        this.coveredFrom = coveredFrom;
        this.closedAtCheckpoint = closedAtCheckpoint;
        lastRelevantCheckpoint = closedAtCheckpoint;
    }

    void accept(JsonNode event) {
        UUID id = UUID.fromString(event.path("inputEventId").textValue());
        if (!eventIds.add(id)) {
            throw new VclException("WINDOW_INPUT_EVENT_DUPLICATE", "");
        }
        var subject = ObservationFields.identity(event, plan.subjectField(), id);
        var occurrence = ObservationFields.identity(event, plan.occurrenceField(), id);
        if (
            (subject != null && !subject.equals(key.subjectDigest())) ||
            (occurrence != null && !occurrence.equals(key.occurrenceDigest()))
        ) {
            return;
        }
        var fields = ObservationFields.all(event, id);
        var selection = plan.input().select(fields);
        if (selection == VclJournalInputPlan.Selection.EXCLUDED) {
            return;
        }
        long checkpoint = VclObservationReadiness.checkpoint(event.path("checkpoint").textValue());
        lastRelevantCheckpoint = Math.max(lastRelevantCheckpoint, checkpoint);
        if (checkpoint > closedAtCheckpoint && correctionRequired == null) {
            correctionRequired = id;
        }
        var eventTime = Instant.parse(event.path("eventTime").textValue());
        boolean relevant = !eventTime.isBefore(coveredFrom) || checkpoint > closedAtCheckpoint;
        if (selection == VclJournalInputPlan.Selection.UNKNOWN) {
            if (unresolvedFilter == null && relevant) {
                unresolvedFilter = id;
            }
            return;
        }
        if (subject == null || occurrence == null) {
            if (unresolvedIdentity == null && relevant) {
                unresolvedIdentity = id;
            }
            return;
        }
        if (observations.size() >= VclDurationWitnessKernel.MAX_INPUTS) {
            throw new VclException("WITNESS_INPUT_LIMIT", "");
        }
        observations.add(
            new VclSessionAbsenceKernel.Sample(
                key,
                id,
                eventTime,
                Instant.parse(event.path("recordedAt").textValue()),
                fields
            )
        );
    }

    VclSessionAbsenceKernel.InputCut cut(SourceCaptureSnapshot input) {
        return new VclSessionAbsenceKernel.InputCut(
            plan.source().id(),
            plan.source().revision(),
            input.snapshotId(),
            input.inputGeneration(),
            input.capturedHeadCheckpoint(),
            observations,
            unresolvedIdentity,
            correctionRequired,
            unresolvedFilter
        );
    }

    long lastRelevantCheckpoint() {
        return lastRelevantCheckpoint;
    }
}
