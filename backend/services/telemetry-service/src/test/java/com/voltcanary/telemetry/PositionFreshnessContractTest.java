package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.business.position.PositionFreshness;
import com.voltcanary.telemetry.dto.PositionEvidence;
import com.voltcanary.telemetry.repository.PositionRepository;
import com.voltcanary.telemetry.service.PositionReads;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PositionFreshnessContractTest {

    @Test
    void actualReadDerivationKeepsThirtySecondEdgeAndEmptyPositionDistinct() {
        var repository = mock(PositionRepository.class);
        var reads = new PositionReads(repository);
        var device = UUID.randomUUID();
        var recorded = Instant.parse("2026-10-01T00:00:00Z");
        var point = new PositionEvidence.Point(recorded, recorded, 44, 20, null, null, List.of());
        when(repository.latest(device, "gps", recorded.plusSeconds(30))).thenReturn(point);
        when(repository.latest(device, "gps", recorded.plusSeconds(30).plusNanos(1))).thenReturn(
            point
        );
        assertThat(reads.latest(device, "gps", recorded.plusSeconds(30)).freshness()).isEqualTo(
            PositionFreshness.FRESH
        );
        assertThat(
            reads.latest(device, "gps", recorded.plusSeconds(30).plusNanos(1)).freshness()
        ).isEqualTo(PositionFreshness.STALE);
        var absent = reads.latest(device, "absent", recorded);
        assertThat(absent.freshness()).isEqualTo(PositionFreshness.NO_DATA);
        assertThat(absent.position()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "true", "null", "\"0\"", "\"UNKNOWN\"", "\"OBSERVED\"" })
    void ownerPositionContractRejectsOrdinalsAndAdapterOnlyUnknown(String value) {
        assertThatThrownBy(() ->
            new ObjectMapper().readValue(
                "{\"freshness\":" + value + "}",
                PositionEvidence.Latest.class
            )
        ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
    }
}
