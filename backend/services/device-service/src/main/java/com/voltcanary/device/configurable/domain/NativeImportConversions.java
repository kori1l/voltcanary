package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.vcl.VclBooleanTokens;
import com.voltcanary.vcl.VclDurationUnit;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportConversionMethod;
import com.voltcanary.vcl.VclImportDecimalSeparator;
import com.voltcanary.vcl.VclImportDstPolicy;
import com.voltcanary.vcl.VclImportInstantFormat;
import com.voltcanary.vcl.VclImportRounding;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclType;
import com.voltcanary.vcl.VclUnits;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.regex.Pattern;

/** The declared conversions of an import column: each one turns a typed literal into another. */
final class NativeImportConversions {

    private static final int UNAMBIGUOUS_OFFSET_COUNT = 1;
    private static final DateTimeFormatter LOCAL_TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern(
        "uuuu-MM-dd HH:mm:ss"
    ).withResolverStyle(ResolverStyle.STRICT);
    private static final VclParser PARSER = new VclParser();
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private NativeImportConversions() {}

    static JsonNode apply(
        JsonNode literal,
        JsonNode conversion,
        NativeImportInput.ReferenceResolver references
    ) {
        VclImportConversionMethod method;
        try {
            method = VclImportConversionMethod.fromWire(conversion.path("method").textValue());
        } catch (IllegalArgumentException failure) {
            throw new VclException("IMPORT_CONVERSION_UNSUPPORTED", "");
        }
        if (method == VclImportConversionMethod.IDENTITY) {
            return literal;
        }
        if (method == VclImportConversionMethod.RESOLVE_REF) {
            return references.resolve(literal, conversion);
        }
        String text = literal.path("value").asText();
        try {
            var result = switch (method) {
                case PARSE_INT64 -> int64(text, conversion);
                case PARSE_DECIMAL -> decimal(text, conversion);
                case PARSE_BOOLEAN -> JSON.objectNode()
                    .put("type", VclType.Kind.BOOLEAN.name())
                    .put("value", VclBooleanTokens.parse(conversion, "").evaluate(text, ""));
                case PARSE_DATE -> JSON.objectNode()
                    .put("type", VclType.Kind.DATE.name())
                    .put("value", LocalDate.parse(text).toString());
                case PARSE_INSTANT -> JSON.objectNode()
                    .put("type", VclType.Kind.INSTANT.name())
                    .put("value", instant(text, conversion));
                case PARSE_DURATION -> duration(text, conversion);
                case CONVERT_UNIT -> unit(text, conversion);
                default -> throw new VclException("IMPORT_CONVERSION_UNSUPPORTED", "");
            };
            if (
                List.of(
                    VclImportConversionMethod.PARSE_INT64,
                    VclImportConversionMethod.PARSE_DECIMAL
                ).contains(method) &&
                literal.has("unit")
            ) {
                result.set("unit", literal.path("unit"));
            }
            return PARSER.literal(result.toString());
        } catch (NumberFormatException | DateTimeException invalid) {
            throw new VclException("TYPE_MISMATCH", "");
        } catch (ArithmeticException loss) {
            throw new VclException("PRECISION_LOSS", "");
        }
    }

    private static ObjectNode int64(String text, JsonNode conversion) {
        String number = conversion.path("trim").asBoolean() ? text.strip() : text;
        require(number.matches("-?(0|[1-9][0-9]*)"), "TYPE_MISMATCH");
        return JSON.objectNode()
            .put("type", VclType.Kind.INT64.name())
            .put("value", Long.toString(Long.parseLong(number)));
    }

    private static ObjectNode decimal(String text, JsonNode conversion) {
        String separator = VclImportDecimalSeparator.parse(
            conversion.path("decimalSeparator"),
            ""
        ).wireValue();
        require(
            text.matches("-?(0|[1-9][0-9]*)(" + Pattern.quote(separator) + "[0-9]+)?"),
            "TYPE_MISMATCH"
        );
        var number = new BigDecimal(text.replace(separator, ".")).setScale(
            conversion.path("scale").intValue(),
            VclImportRounding.parse(conversion.path("rounding").textValue(), "").roundingMode()
        );
        return JSON.objectNode()
            .put("type", VclType.Kind.DECIMAL.name())
            .put("value", number.toPlainString());
    }

    private static ObjectNode duration(String text, JsonNode conversion) {
        require(text.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?"), "TYPE_MISMATCH");
        BigDecimal factor = BigDecimal.valueOf(
            VclDurationUnit.parse(conversion.path("sourceUnit").textValue(), "").microseconds()
        );
        BigDecimal micros = new BigDecimal(text).multiply(factor);
        return JSON.objectNode()
            .put("type", VclType.Kind.DURATION.name())
            .put("value", Long.toString(micros.longValueExact()));
    }

    private static ObjectNode unit(String text, JsonNode conversion) {
        BigDecimal number = VclUnits.standard().convert(
            new BigDecimal(text),
            conversion.path("sourceUnit").asText(),
            conversion.path("targetUnit").asText(),
            MathContext.UNLIMITED
        );
        return JSON.objectNode()
            .put("type", VclType.Kind.DECIMAL.name())
            .put("value", number.toPlainString())
            .put("unit", conversion.path("targetUnit").asText());
    }

    private static String instant(String text, JsonNode config) {
        if (
            VclImportInstantFormat.parse(config.path("format"), "") ==
            VclImportInstantFormat.RFC3339_OFFSET
        ) {
            return OffsetDateTime.parse(text).toInstant().toString();
        }
        var local = LocalDateTime.parse(text, LOCAL_TIMESTAMP_FORMAT);
        var offsets = ZoneId.of(config.path("timezone").asText()).getRules().getValidOffsets(local);
        require(!offsets.isEmpty(), "DST_GAP");
        var policy = VclImportDstPolicy.parse(config.path("dstPolicy").textValue(), "");
        require(
            offsets.size() == UNAMBIGUOUS_OFFSET_COUNT || policy != VclImportDstPolicy.REJECT,
            "DST_AMBIGUOUS"
        );
        return local
            .toInstant(
                switch (policy) {
                    case LATER -> offsets.getLast();
                    case EARLIER, REJECT -> offsets.getFirst();
                }
            )
            .toString();
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
