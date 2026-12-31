package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class VclImportChecks {

    private static final Map<VclImportConversionMethod, VclType.Kind> PARSERS = Map.of(
        VclImportConversionMethod.PARSE_INT64,
        VclType.Kind.INT64,
        VclImportConversionMethod.PARSE_DECIMAL,
        VclType.Kind.DECIMAL,
        VclImportConversionMethod.PARSE_BOOLEAN,
        VclType.Kind.BOOLEAN,
        VclImportConversionMethod.PARSE_DATE,
        VclType.Kind.DATE,
        VclImportConversionMethod.PARSE_INSTANT,
        VclType.Kind.INSTANT,
        VclImportConversionMethod.PARSE_DURATION,
        VclType.Kind.DURATION
    );
    private final VclUnits units;
    private final VclCompiler.Session owner;

    VclImportChecks(VclUnits units, VclCompiler.Session owner) {
        this.units = units;
        this.owner = owner;
    }

    void check(JsonNode spec, VclImportMode mode, VclImportFormat format) {
        var dataset = owner.dataset(spec.path("target"), "/spec/target");
        var fields = owner.fields(dataset.path("fields"), "/spec/target");
        owner.precondition(dataset, spec.path("targetPrecondition"));
        VclCompiler.unique(spec.path("columns"), "sourceColumn", "/spec/columns");
        var mapped = VclCompiler.unique(spec.path("columns"), "targetFieldId", "/spec/columns");
        var keys = VclCompiler.strings(spec.path("keyFields"));
        VclException.require(
            !keys.isEmpty() && keys.equals(VclCompiler.strings(dataset.path("keyFieldIds"))),
            "UNIQUE_TARGET_KEY_REQUIRED",
            "/spec/keyFields"
        );
        for (var key : keys) {
            VclExpressionTypes.field(fields, key, "/spec/keyFields");
        }
        if (mode.isAtomic()) {
            VclException.require(
                spec.at("/limits/maxRows").asLong() <= VclImportProfile.MAX_ATOMIC_ROWS,
                "ATOMIC_ROW_LIMIT",
                "/spec/limits/maxRows"
            );
        }
        for (var column : spec.path("columns")) {
            if (format == VclImportFormat.CSV) {
                VclException.require(
                    VclType.Kind.valueOf(column.path("sourceType").asText()) == VclType.Kind.TEXT,
                    "SOURCE_TYPE_MISMATCH",
                    "/spec/columns"
                );
            }
            var target = VclExpressionTypes.field(
                fields,
                column.path("targetFieldId").asText(),
                "/spec/columns"
            );
            column(
                column,
                new VclType(
                    VclType.Kind.valueOf(column.path("sourceType").asText()),
                    false,
                    column.path("sourceUnit").isNull() ? "1" : column.path("sourceUnit").asText(),
                    null
                ),
                target
            );
        }
        fields.forEach((id, type) ->
            VclException.require(
                type.nullable() || mapped.contains(id),
                "REQUIRED_FIELD_MISSING",
                "/spec/columns"
            )
        );
        var hash = owner.metadata.artifactSha256(UUID.fromString(spec.path("artifactId").asText()));
        VclException.require(
            hash.isPresent() && hash.get().equals(spec.path("artifactSha256").asText()),
            "ARTIFACT_HASH_MISMATCH",
            "/spec/artifactSha256"
        );
    }

    void column(JsonNode column, VclType source, VclType target) {
        String path = "/spec/columns";
        VclException.require(
            source.kind().name().equals(column.path("sourceType").asText()),
            "SOURCE_TYPE_MISMATCH",
            path
        );
        VclException.require(
            source
                .unit()
                .equals(
                    column.path("sourceUnit").isNull() ? "1" : column.path("sourceUnit").asText()
                ),
            "UNIT_MISMATCH",
            path
        );
        VclType current = source;
        for (var conversion : column.path("conversions")) {
            current = conversion(current, conversion, path);
        }
        target.compatible(current, path);
        VclException.require(
            VclImportEmptyValue.parse(column.path("emptyValue").textValue(), path) !=
                VclImportEmptyValue.AS_NULL ||
                target.nullable(),
            "NULL_NOT_ALLOWED",
            path
        );
    }

    private VclType conversion(VclType input, JsonNode config, String path) {
        VclImportConversionMethod method = VclImportConversionMethod.parse(
            config.path("method"),
            path
        );
        if (PARSERS.containsKey(method)) {
            VclExpressionTypes.require(input, VclType.Kind.TEXT, path);
            if (method == VclImportConversionMethod.PARSE_BOOLEAN) {
                VclBooleanTokens.parse(config, path);
            }
            if (
                method == VclImportConversionMethod.PARSE_INSTANT &&
                VclImportInstantFormat.parse(config.path("format"), path) ==
                    VclImportInstantFormat.LOCAL_DATE_TIME
            ) {
                try {
                    ZoneId.of(config.path("timezone").asText());
                } catch (DateTimeException invalid) {
                    throw new VclException("TIMEZONE_INVALID", path);
                }
            }
            if (method == VclImportConversionMethod.PARSE_DURATION) {
                VclException.require(
                    input.unit().equals("1") ||
                        input.unit().equals(config.path("sourceUnit").asText()),
                    "UNIT_MISMATCH",
                    path
                );
                return new VclType(VclType.Kind.DURATION, input.nullable(), "1", null);
            }
            if (
                !Set.of(
                    VclImportConversionMethod.PARSE_DECIMAL,
                    VclImportConversionMethod.PARSE_INT64
                ).contains(method)
            ) {
                VclException.require(input.unit().equals("1"), "UNIT_MISMATCH", path);
            }
            return new VclType(PARSERS.get(method), input.nullable(), input.unit(), null);
        }
        if (method == VclImportConversionMethod.CONVERT_UNIT) {
            VclException.require(input.numeric(), "CONVERSION_TYPE_MISMATCH", path);
            String source = config.path("sourceUnit").asText();
            String target = config.path("targetUnit").asText();
            VclException.require(input.unit().equals(source), "IMPORT_UNIT_MISMATCH", path);
            VclException.require(
                units
                    .require(source, path)
                    .dimension()
                    .equals(units.require(target, path).dimension()),
                "IMPORT_UNIT_MISMATCH",
                path
            );
            return new VclType(VclType.Kind.DECIMAL, input.nullable(), target, null);
        }
        if (method == VclImportConversionMethod.RESOLVE_REF) {
            var dataset = owner.dataset(config.path("target"), path);
            var field = VclExpressionTypes.field(
                owner.fields(dataset.path("fields"), path),
                config.path("keyFieldId").asText(),
                path
            );
            input.compatible(field, path);
            VclException.require(
                VclCompiler.strings(dataset.path("keyFieldIds")).equals(
                    List.of(config.path("keyFieldId").asText())
                ),
                "REF_AMBIGUOUS",
                path
            );
            return new VclType(
                VclType.Kind.REF,
                false,
                "1",
                VclReferenceTarget.dataset(UUID.fromString(config.at("/target/datasetId").asText()))
            );
        }
        VclException.require(method == VclImportConversionMethod.IDENTITY, "METHOD_UNKNOWN", path);
        return input;
    }
}
