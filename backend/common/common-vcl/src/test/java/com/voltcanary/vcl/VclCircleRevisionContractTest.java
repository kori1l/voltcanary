package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VclCircleRevisionContractTest {

    @Test
    void canonicalGeometryRetainsIndependentDigestAndOwnerRoundTrip() throws Exception {
        var circle = VclCircleRevision.create(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            UUID.fromString("00000000-0000-0000-0000-000000000002"),
            1,
            new VclCircleRevision.Definition(24, 60, "100.000")
        );
        assertEquals("100", circle.geometry().radiusMetres());
        assertEquals(
            "67bbc45df3a4c629b8226ec521e90d5611d152b212d053431780e082b9a23b19",
            circle.digest()
        );
        assertEquals(circle, VclCircleRevision.parse(new ObjectMapper().writeValueAsBytes(circle)));
    }

    @Test
    void radiusBoundaryIsExactAndPointBoundsRejectNonFiniteValues() {
        assertEquals(
            "20100000",
            new VclCircleRevision.Definition(-180, 90, "20100000.000000000000").radiusMetres()
        );
        assertEquals(
            "0.000000000001",
            new VclCircleRevision.Definition(0, 0, "0.000000000001").radiusMetres()
        );
        for (String radius : new String[] {
            "20100000.000000000001",
            "0",
            "-1",
            "1e3",
            "0.0000000000001",
        }) {
            assertEquals(
                "SPATIAL_CIRCLE_INVALID",
                assertThrows(VclException.class, () ->
                    new VclCircleRevision.Definition(0, 0, radius)
                ).code()
            );
        }
        assertThrows(VclException.class, () ->
            new VclCircleRevision.Definition(Double.NaN, 0, "1")
        );
        assertThrows(VclException.class, () -> new VclCircleRevision.Definition(0, 91, "1"));
    }
}
