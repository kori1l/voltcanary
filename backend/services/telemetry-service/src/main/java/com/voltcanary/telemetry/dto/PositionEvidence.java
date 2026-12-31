package com.voltcanary.telemetry.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.business.position.PositionFreshness;
import com.voltcanary.common.web.PositionFreshnessJsonDeserializer;
import com.voltcanary.telemetry.domain.PositionPoint;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PositionEvidence {

    private PositionEvidence() {}

    public record Recording(List<PositionPoint> points, Instant nextCursor, boolean hasMore) {}

    public record Latest(
        UUID deviceId,
        String sourceId,
        Instant asOf,
        @JsonDeserialize(using = PositionFreshnessJsonDeserializer.class)
        PositionFreshness freshness,
        PositionPoint position
    ) {
        public Latest {
            Objects.requireNonNull(freshness, "Position freshness is required");
        }
    }

    public record History(
        UUID deviceId,
        String sourceId,
        Instant from,
        Instant to,
        List<PositionPoint> points,
        int returnedCount,
        boolean truncated
    ) {}

    public record Evidence(Latest latest, History history) {}

    public record Fleet(List<Latest> fleet, List<History> tracks) {}
}
