package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VclSourceCoverageContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @ParameterizedTest
    @ValueSource(
        strings = {
            "PROOF_UNAVAILABLE",
            "JOURNAL_UNAVAILABLE",
            "GENERATION_CHANGED",
            "SOURCE_GAP",
            "CONTRADICTORY_OBSERVATION",
        }
    )
    void ownerReasonsProjectIntoReaderReasonsWithoutSupplyingUsableEvidence(String reason) {
        var wire = unknown();
        wire.put("reason", reason);
        var actual = VclSourceCoverage.parse(bytes(wire));
        assertEquals(VclSourceCoverageStatus.UNKNOWN, actual.coverage());
        assertEquals(reason, actual.reason().name());
        assertFalse(actual.qualifiesEventTime());
        assertThrows(VclException.class, actual::eventTimeDigest);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"0\"",
            "\"PROOF_OUTSIDE_CAPTURED_CUT\"",
            "\"proof_unavailable\"",
            "\"READY\"",
        }
    )
    void malformedAndReaderOnlyReasonsCannotArriveAsOwnerEvidence(String value) throws Exception {
        var wire = unknown();
        wire.set("reason", mapper.readTree(value));
        assertInvalid(wire);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"0\"",
            "\"READY\"",
            "\"QUALIFIED\"",
            "\"covered\"",
        }
    )
    void coverageDiscriminatorIsStrictAtTheActualOwnerCodec(String value) throws Exception {
        var wire = covered();
        wire.set("coverage", mapper.readTree(value));
        assertInvalid(wire);
    }

    @Test
    void qualifiedEventTimeDigestKeepsIndependentWireInputsAndExactBytes() throws Exception {
        var wire = covered();
        var actual = VclSourceCoverage.parse(bytes(wire));
        assertTrue(actual.qualifiesEventTime());
        assertEquals(VclSourceCoverageStatus.COVERED, actual.coverage());
        assertEquals(
            VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1,
            actual.evidence().eventTimeBasis()
        );
        assertEquals(
            "afd1a6cae96ea77d5caa8902def5087cffc8ae80c268082af44b0b2d4b6aca44",
            actual.eventTimeDigest()
        );
        assertEquals(wire, mapper.readTree(mapper.writeValueAsBytes(actual)));
        var unsigned = covered();
        unsigned.remove("acceptedAt");
        ((ObjectNode) unsigned.path("evidence")).remove("eventTimeBasis");
        assertFalse(VclSourceCoverage.parse(bytes(unsigned)).qualifiesEventTime());
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"0\"",
            "\"UNQUALIFIED\"",
            "\"SOURCE_EVENT_TIME_V2\"",
        }
    )
    void unsupportedEventTimeBasisIsNotAnUnsignedLegacyProof(String value) throws Exception {
        var wire = covered();
        ((ObjectNode) wire.path("evidence")).set("eventTimeBasis", mapper.readTree(value));
        assertInvalid(wire);
    }

    @Test
    void typeMembershipDoesNotReplaceAcceptedTimeIntervalSequenceAndCompositeGuards() throws Exception {
        var wire = covered();
        wire.remove("acceptedAt");
        assertInvalid(wire);
        wire = covered();
        wire.put("acceptedAt", "2026-11-01T00:59:59Z");
        assertInvalid(wire);
        wire = covered();
        wire.put("reason", "SOURCE_GAP");
        assertInvalid(wire);
        wire = covered();
        ((ObjectNode) wire.at("/evidence/position")).put("sequence", "0");
        assertInvalid(wire);
        wire = covered();
        ((ObjectNode) wire.at("/evidence/position")).put("sequence", "1000000000000000000");
        assertInvalid(wire);
        wire = covered();
        ((ObjectNode) wire.path("evidence")).put("until", "2026-11-02T00:00:00.000001Z");
        wire.put("acceptedAt", "2026-11-02T01:00:00Z");
        assertInvalid(wire);
        wire = covered();
        var parts = ((ObjectNode) wire.path("evidence")).putArray("parts");
        for (int index = 100; index < 164; index++) {
            parts.add(String.format("00000000-0000-0000-0000-%012d", index));
        }
        assertTrue(VclSourceCoverage.parse(bytes(wire)).qualifiesEventTime());
        parts.add("00000000-0000-0000-0000-000000000164");
        assertInvalid(wire);
    }

    private void assertInvalid(ObjectNode wire) {
        var error = assertThrows(VclException.class, () -> VclSourceCoverage.parse(bytes(wire)));
        assertEquals("OWNER_SNAPSHOT_INVALID", error.code());
    }

    private byte[] bytes(ObjectNode wire) {
        return wire.toString().getBytes(StandardCharsets.UTF_8);
    }

    private ObjectNode unknown() {
        return mapper
            .createObjectNode()
            .put("proofId", "00000000-0000-0000-0000-000000000001")
            .put("snapshotId", "00000000-0000-0000-0000-000000000002")
            .put("coverage", "UNKNOWN")
            .put("reason", "PROOF_UNAVAILABLE")
            .putNull("inputGeneration")
            .putNull("requiredCheckpoint")
            .putNull("evidence");
    }

    private ObjectNode covered() throws Exception {
        return (ObjectNode) mapper.readTree(
            """
            {"proofId":"00000000-0000-0000-0000-000000000001","snapshotId":"00000000-0000-0000-0000-000000000002",
             "inputGeneration":"00000000-0000-0000-0000-000000000003","coverage":"COVERED","reason":null,"requiredCheckpoint":"9",
             "acceptedAt":"2026-11-01T01:00:00Z","evidence":{
              "proofId":"00000000-0000-0000-0000-000000000001","inputGeneration":"00000000-0000-0000-0000-000000000003",
              "position":{"epoch":"00000000-0000-0000-0000-000000000004","sequence":"7"},
              "from":"2026-11-01T00:00:00Z","until":"2026-11-01T01:00:00Z","eventTimeBasis":"SOURCE_EVENT_TIME_V1"}}
            """
        );
    }
}
