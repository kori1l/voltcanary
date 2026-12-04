package com.voltcanary.device.configurable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.configurable.domain.NativeQueryPage;
import com.voltcanary.device.configurable.port.NativeRowQueries;
import java.util.List;
import org.junit.jupiter.api.Test;

class NativeQueryMetadataContractTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private static final String MANIFEST = """
    {"datasetId":"00000000-0000-0000-0000-000000000001","schemaRevision":1,
     "generation":"00000000-0000-0000-0000-000000000002","dataVersion":4,
     "schemaDigest":"schema","accessScopeDigest":"scope","queryDigest":"query",
     "consistency":"SNAPSHOT","snapshotId":"00000000-0000-0000-0000-000000000003"}
    """;

    @Test
    void actualAsOfReaderRejectsOrdinalForeignStatusAndInvalidOutcomeTuples() throws Exception {
        String valid =
            "{\"status\":\"UNKNOWN\",\"reason\":\"ASOF_MISSING\",\"row\":null,\"readManifest\":" +
            MANIFEST +
            "}";
        var decoded = mapper.readValue(valid, NativeRowQueries.AsOf.class);
        assertEquals("UNKNOWN", mapper.valueToTree(decoded).path("status").textValue());
        assertEquals("ASOF_MISSING", mapper.valueToTree(decoded).path("reason").textValue());
        for (String status : List.of("0", "true", "\"COVERED\"", "\"KNOWN\"", "null")) {
            String malformed = valid.replace("\"status\":\"UNKNOWN\"", "\"status\":" + status);
            assertThrows(Exception.class, () ->
                mapper.readValue(malformed, NativeRowQueries.AsOf.class)
            );
        }
        assertThrows(Exception.class, () ->
            mapper.readValue(
                valid.replace("ASOF_MISSING", "SOURCE_CAPTURE_UNAVAILABLE"),
                NativeRowQueries.AsOf.class
            )
        );
    }

    @Test
    void manifestReaderKeepsHistoryIndependentOfRequestReadModes() throws Exception {
        var history = MANIFEST.replace("SNAPSHOT", "HISTORY").replace(
            "\"00000000-0000-0000-0000-000000000003\"",
            "null"
        );
        var decoded = mapper.readValue(history, NativeQueryPage.ReadManifest.class);
        assertEquals("HISTORY", mapper.valueToTree(decoded).path("consistency").textValue());
        assertThrows(Exception.class, () ->
            mapper.readValue(
                MANIFEST.replace("\"SNAPSHOT\"", "0"),
                NativeQueryPage.ReadManifest.class
            )
        );
        assertThrows(Exception.class, () ->
            mapper.readValue(
                MANIFEST.replace("SNAPSHOT", "LIVE"),
                NativeQueryPage.ReadManifest.class
            )
        );
    }
}
