package com.voltcanary.device.configurable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.device.configurable.domain.NativeImportInput;
import com.voltcanary.vcl.VclException;
import java.util.List;
import org.junit.jupiter.api.Test;

class NativeImportConversionContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void emptyValuesRequireAnExplicitAdmittedPolicy() throws Exception {
        assertEquals("NULL", convert("", "AS_NULL", "[]").path("type").textValue());
        assertEquals("", convert("", "PRESERVE_EMPTY", "[]").path("value").textValue());
        code("TYPE_MISMATCH", () -> convert("", "REJECT", "[]"));
        code("IMPORT_CONVERSION_UNSUPPORTED", () -> convert("", "unknown", "[]"));
    }

    @Test
    void roundingAndSeparatorNeverFallThroughToAnImplicitChoice() throws Exception {
        String conversion = """
        [{"method":"parse_decimal","decimalSeparator":".","scale":2,"rounding":"HALF_EVEN"}]
        """;
        assertEquals("1.24", convert("1.235", "REJECT", conversion).path("value").textValue());
        code("PRECISION_LOSS", () ->
            convert("1.235", "REJECT", conversion.replace("HALF_EVEN", "REJECT"))
        );
        code("IMPORT_CONVERSION_UNSUPPORTED", () ->
            convert("1.235", "REJECT", conversion.replace("HALF_EVEN", "UNKNOWN"))
        );
        code("FORMAT_INVALID", () ->
            convert("1;235", "REJECT", conversion.replace("\".\"", "\";\""))
        );
    }

    @Test
    void localTimestampPoliciesKeepBothOverlapOffsetsAndRejectUnknownValues() throws Exception {
        String conversion = """
        [{"method":"parse_instant","format":"YYYY-MM-DD HH:mm:ss","timezone":"Europe/Belgrade","dstPolicy":"EARLIER"}]
        """;
        String local = "2026-10-25 02:30:00";
        assertEquals(
            "2026-10-25T00:30:00Z",
            convert(local, "REJECT", conversion).path("value").textValue()
        );
        assertEquals(
            "2026-10-25T01:30:00Z",
            convert(local, "REJECT", conversion.replace("EARLIER", "LATER"))
                .path("value")
                .textValue()
        );
        code("DST_AMBIGUOUS", () ->
            convert(local, "REJECT", conversion.replace("EARLIER", "REJECT"))
        );
        code("IMPORT_CONVERSION_UNSUPPORTED", () ->
            convert(local, "REJECT", conversion.replace("EARLIER", "UNKNOWN"))
        );
        code("FORMAT_INVALID", () ->
            convert(local, "REJECT", conversion.replace("YYYY-MM-DD HH:mm:ss", "unknown"))
        );
        assertEquals(
            "2026-10-25T00:30:00Z",
            convert(
                "2026-10-25T02:30:00+02:00",
                "REJECT",
                "[{\"method\":\"parse_instant\",\"format\":\"RFC3339_OFFSET\"}]"
            )
                .path("value")
                .textValue()
        );
    }

    @Test
    void foreignMethodsAndInvalidDurationUnitsFailBeforeConversion() {
        for (String method : List.of("read_stream", "add", "PARSE_INT64", "unknown")) {
            code("IMPORT_CONVERSION_UNSUPPORTED", () ->
                convert("1", "REJECT", "[{\"method\":\"" + method + "\"}]")
            );
        }
        code("UNIT_MISMATCH", () ->
            convert("1", "REJECT", "[{\"method\":\"parse_duration\",\"sourceUnit\":\"day\"}]")
        );
    }

    private JsonNode convert(String value, String empty, String conversions) throws Exception {
        ObjectNode column = mapper
            .createObjectNode()
            .put("sourceColumn", "value")
            .put("sourceType", "TEXT")
            .putNull("sourceUnit")
            .put("emptyValue", empty);
        column.set("conversions", mapper.readTree(conversions));
        return NativeImportInput.convert(mapper.createObjectNode().put("value", value), column);
    }

    private static void code(String expected, Checked action) {
        assertEquals(expected, assertThrows(VclException.class, action::run).code());
    }

    @FunctionalInterface
    private interface Checked {
        void run() throws Exception;
    }
}
