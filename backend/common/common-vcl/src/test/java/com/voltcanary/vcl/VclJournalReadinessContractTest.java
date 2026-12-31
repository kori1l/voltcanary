package com.voltcanary.vcl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VclJournalReadinessContractTest {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"COVERED\"",
            "\"SOURCE_EVENT_TIME_V1\"",
            "\"READY\"",
            "\"0\"",
        }
    )
    void sourceProofValuesAndMalformedMetadataCannotQualifyTheJournal(
        String input
    ) throws Exception {
        for (String field : List.of(
            "transitionCoverage",
            "deletionCoverage",
            "eventTimeProvenance"
        )) {
            var wire = ready();
            wire.set(field, mapper.readTree(input));
            assertInvalid(wire);
        }
    }

    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @ParameterizedTest
    @ValueSource(
        strings = { "DISABLED", "SCHEMA_PENDING", "AWAITING_INPUT", "INPUT_PENDING", "READY" }
    )
    void actualOwnerCodecRetainsNamesAndDoesNotInventGenerationForAbsentStates(
        String state
    ) throws Exception {
        var wire = ready();
        wire.put("state", state);
        if (!state.equals("READY")) {
            wire.put("journalReady", false);
            for (String field : List.of(
                "inputGeneration",
                "generationStartCheckpoint",
                "headCheckpoint",
                "generationStartedAt"
            )) {
                wire.putNull(field);
            }
        }
        var decoded = VclObservationReadiness.parse(bytes(wire));
        assertEquals(state, decoded.state().name());
        assertEquals(wire, mapper.readTree(mapper.writeValueAsBytes(decoded)));
        assertFalse(decoded.negativeEvidenceReady());
        assertFalse(decoded.ruleExecutionReady());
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
            "\"ready\"",
            "\"ACCEPTED\"",
            "\"PAGE_ROWS\"",
        }
    )
    void malformedReceiptOrPaginationStatesAreRejectedAtTheReadinessBoundary(
        String input
    ) throws Exception {
        var wire = ready();
        wire.set("state", mapper.readTree(input));
        assertInvalid(wire);
    }

    @Test
    void enumMembershipDoesNotReplaceReadinessGenerationAndConservativeEvidenceGuards() throws Exception {
        var wire = ready();
        wire.put("journalReady", false);
        assertInvalid(wire);
        wire = ready();
        wire.put("state", "INPUT_PENDING");
        assertInvalid(wire);
        wire = ready();
        wire.put("generationStartCheckpoint", "1");
        assertInvalid(wire);
        wire = ready();
        wire.put("inputGeneration", wire.at("/pin/snapshotId").asText());
        assertInvalid(wire);
        for (String field : List.of("negativeEvidenceReady", "ruleExecutionReady")) {
            wire = ready();
            wire.put(field, true);
            assertInvalid(wire);
        }
        for (String field : List.of(
            "transitionCoverage",
            "deletionCoverage",
            "eventTimeProvenance"
        )) {
            wire = ready();
            wire.put(field, "QUALIFIED");
            assertInvalid(wire);
        }
        wire = ready();
        wire.put("maximumGapUs", 1);
        assertInvalid(wire);
        wire = ready();
        wire.put("generationStartedAt", "2026-11-01T00:00:00.123456001Z");
        assertInvalid(wire);
    }

    @Test
    void textualCheckpointsRetainTheFullSignedLongRangeWithoutNumericCoercion() {
        assertEquals(0, VclObservationReadiness.checkpoint("0"));
        assertEquals(Long.MAX_VALUE, VclObservationReadiness.checkpoint("9223372036854775807"));
        for (String value : List.of(
            "-1",
            "+1",
            "01",
            "1.0",
            "1e3",
            "9223372036854775808",
            "10000000000000000000"
        )) {
            assertThrows(IllegalArgumentException.class, () ->
                VclObservationReadiness.checkpoint(value)
            );
        }
    }

    @Test
    void actualReadCodecRetainsPageAndBodyBudgets() throws Exception {
        var pin = VclObservationReadiness.parse(bytes(ready())).pin();
        var request = new VclObservationRead(
            pin,
            UUID.fromString("00000000-0000-0000-0000-000000000005"),
            "0",
            "1",
            128
        );
        assertEquals(128, VclObservationRead.parse(request.bytes()).limit());
        var wire = (ObjectNode) mapper.readTree(request.bytes());
        for (int invalid : List.of(0, 129)) {
            wire.put("limit", invalid);
            assertThrows(VclException.class, () -> VclObservationRead.parse(bytes(wire)));
        }
        String json = new String(request.bytes(), StandardCharsets.UTF_8);
        String bounded = json + " ".repeat(8192 - json.length());
        assertEquals(request, VclObservationRead.parse(bounded.getBytes(StandardCharsets.UTF_8)));
        assertThrows(VclException.class, () ->
            VclObservationRead.parse((bounded + " ").getBytes(StandardCharsets.UTF_8))
        );
    }

    private void assertInvalid(ObjectNode value) {
        var failure = assertThrows(VclException.class, () ->
            VclObservationReadiness.parse(bytes(value))
        );
        assertEquals("OWNER_SNAPSHOT_INVALID", failure.code());
    }

    private byte[] bytes(ObjectNode value) {
        return value.toString().getBytes(StandardCharsets.UTF_8);
    }

    private ObjectNode ready() throws Exception {
        var value = (ObjectNode) mapper.readTree(
            """
            {"pin":{"bindingId":"00000000-0000-0000-0000-000000000001","accountId":"00000000-0000-0000-0000-000000000002",
            "deviceId":"00000000-0000-0000-0000-000000000003","externalSourceId":"source","schemaRevision":1,
            "snapshotId":"00000000-0000-0000-0000-000000000004","definitionDigest":"DIGEST"},
            "profile":"accepted-boolean-text-2","state":"READY","inputGeneration":"00000000-0000-0000-0000-000000000005",
            "generationStartCheckpoint":"0","headCheckpoint":"1","generationStartedAt":"2026-11-01T00:00:00.123456Z",
            "journalReady":true,"negativeEvidenceReady":false,"ruleExecutionReady":false,
            "transitionCoverage":"UNKNOWN","deletionCoverage":"UNKNOWN","eventTimeProvenance":"UNQUALIFIED","maximumGapUs":null}
            """
        );
        ((ObjectNode) value.path("pin")).put("definitionDigest", "a".repeat(64));
        return value;
    }
}
