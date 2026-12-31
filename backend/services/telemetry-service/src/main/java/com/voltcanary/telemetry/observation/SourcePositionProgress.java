package com.voltcanary.telemetry.observation;

import com.voltcanary.common.events.telemetry.SourcePosition;
import com.voltcanary.vcl.VclJournalCoverage;
import com.voltcanary.vcl.VclObservationReadiness;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Durable contiguous producer positions. The sequence has no event-time coverage authority. */
@Service
@RequiredArgsConstructor
public class SourcePositionProgress {

    private static final long FIRST_SEQUENCE = 1;
    private static final long SEQUENCE_STEP = 1;
    private static final long NO_OBSERVED_SEQUENCE = 0;
    private static final int LATEST_RANGE_ROWS = 1;
    private static final String STREAM =
        "binding_id=? AND input_generation=? AND snapshot_id=? AND producer_epoch=?";
    private final JdbcTemplate jdbc;
    private final ObservationReadiness readiness;

    public record Evidence(
        UUID inputGeneration,
        UUID snapshotId,
        UUID producerEpoch,
        String contiguousThrough,
        String highestObserved,
        boolean gapPresent,
        VclJournalCoverage upstreamCoverage
    ) {
        public Evidence {
            if (upstreamCoverage != VclJournalCoverage.UNKNOWN) {
                throw new IllegalArgumentException("Position progress cannot assert coverage");
            }
        }
    }

    /** Caller holds the binding's journal lock until observation, ranges and outbox commit together. */
    static void record(
        JdbcTemplate jdbc,
        UUID binding,
        UUID generation,
        UUID snapshot,
        SourcePosition position
    ) {
        long sequence = position.ordinal();
        var epoch = position.epoch();
        var occupied = jdbc.queryForList(
            "SELECT event_id FROM cfg_observation WHERE " + STREAM + " AND producer_sequence=?",
            UUID.class,
            binding,
            generation,
            snapshot,
            epoch,
            sequence
        );
        if (!occupied.isEmpty()) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.SOURCE_POSITION_CONFLICT
            );
        }
        var left = jdbc.queryForList(
            "SELECT first_sequence FROM cfg_source_position_range WHERE " +
                STREAM +
                " AND last_sequence=?",
            Long.class,
            binding,
            generation,
            snapshot,
            epoch,
            sequence - SEQUENCE_STEP
        );
        var right = jdbc.queryForList(
            "SELECT last_sequence FROM cfg_source_position_range WHERE " +
                STREAM +
                " AND first_sequence=?",
            Long.class,
            binding,
            generation,
            snapshot,
            epoch,
            sequence + SEQUENCE_STEP
        );
        if (!left.isEmpty()) {
            jdbc.update(
                "DELETE FROM cfg_source_position_range WHERE " + STREAM + " AND last_sequence=?",
                binding,
                generation,
                snapshot,
                epoch,
                sequence - SEQUENCE_STEP
            );
        }
        if (!right.isEmpty()) {
            jdbc.update(
                "DELETE FROM cfg_source_position_range WHERE " + STREAM + " AND first_sequence=?",
                binding,
                generation,
                snapshot,
                epoch,
                sequence + SEQUENCE_STEP
            );
        }
        jdbc.update(
            """
            INSERT INTO cfg_source_position_range(binding_id,input_generation,snapshot_id,producer_epoch,first_sequence,last_sequence)
            VALUES(?,?,?,?,?,?)
            """,
            binding,
            generation,
            snapshot,
            epoch,
            left.isEmpty() ? sequence : left.getFirst(),
            right.isEmpty() ? sequence : right.getFirst()
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Evidence read(VclObservationReadiness.Pin pin, UUID epoch) {
        var journal = readiness.read(pin);
        if (!journal.journalReady()) {
            throw new ObservationCaptureUnavailable(
                ObservationFailureCode.SOURCE_CAPTURE_UNAVAILABLE
            );
        }
        UUID generation = journal.inputGeneration();
        var prefix = jdbc.queryForList(
            "SELECT last_sequence FROM cfg_source_position_range WHERE " +
                STREAM +
                " AND first_sequence=?",
            Long.class,
            pin.bindingId(),
            generation,
            pin.snapshotId(),
            epoch,
            FIRST_SEQUENCE
        );
        var maximum = jdbc.queryForList(
            "SELECT last_sequence FROM cfg_source_position_range WHERE " +
                STREAM +
                " ORDER BY last_sequence DESC LIMIT ?",
            Long.class,
            pin.bindingId(),
            generation,
            pin.snapshotId(),
            epoch,
            LATEST_RANGE_ROWS
        );
        long through = prefix.isEmpty() ? NO_OBSERVED_SEQUENCE : prefix.getFirst();
        long highest = maximum.isEmpty() ? NO_OBSERVED_SEQUENCE : maximum.getFirst();
        return new Evidence(
            generation,
            pin.snapshotId(),
            epoch,
            Long.toString(through),
            Long.toString(highest),
            highest > through,
            VclJournalCoverage.UNKNOWN
        );
    }
}
