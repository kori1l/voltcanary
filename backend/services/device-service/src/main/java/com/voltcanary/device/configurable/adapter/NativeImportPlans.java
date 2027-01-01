package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeImportInput;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclMutationOperation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Seals exact row IDs, versions and typed mutations before confirmation. */
final class NativeImportPlans {

    private static final int MAX_PLAN_NESTING_DEPTH = 64;
    private static final int MAX_PLAN_NUMBER_LENGTH = 64;

    static final int MAX_PLAN_BYTES = NativeImportLimits.MAX_PLAN_BYTES;
    private static final ObjectMapper STRICT_PLAN_JSON = new ObjectMapper(
        JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(
                StreamReadConstraints.builder()
                    .maxNestingDepth(MAX_PLAN_NESTING_DEPTH)
                    .maxStringLength(NativeImportLimits.MAX_PLAN_STRING_LENGTH)
                    .maxNumberLength(MAX_PLAN_NUMBER_LENGTH)
                    .build()
            )
            .build()
    );

    record Validation(ArrayNode rows, ArrayNode errors, int total, int valid, boolean complete) {
        boolean approvable() {
            return complete && total == valid;
        }
    }

    /** What all rows of one validation share. */
    private record Batch(
        Connection connection,
        NativeDataset dataset,
        String scope,
        UUID job,
        VclDocument document,
        NativeImportReferences references
    ) {}

    /** Identity of an imported row; version and creation time only when the row already exists. */
    private record Matched(UUID record, String version, String createdAt) {}

    private static final String INCOMPLETE_PROFILE = "native-import-incomplete-1";
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private NativeImportPlans() {}

    static JsonNode decode(String canonical) {
        return payload(canonical, true);
    }

    static JsonNode payload(String canonical, boolean array) {
        require(
            canonical != null &&
                canonical.getBytes(StandardCharsets.UTF_8).length <= MAX_PLAN_BYTES,
            "IMPORT_INTEGRITY"
        );
        try (var parser = STRICT_PLAN_JSON.createParser(canonical)) {
            JsonNode plan = STRICT_PLAN_JSON.readTree(parser);
            require(
                plan != null &&
                    (array ? plan.isArray() && plan.size() <= 10_001 : plan.isObject()) &&
                    parser.nextToken() == null,
                "IMPORT_INTEGRITY"
            );
            return plan;
        } catch (IOException invalid) {
            throw new VclException("IMPORT_INTEGRITY", "");
        }
    }

    static Validation validate(
        Connection connection,
        NativeDataset dataset,
        String scope,
        UUID job,
        VclDocument document,
        byte[] bytes,
        Map<UUID, NativeDataset> owners
    ) throws SQLException {
        var spec = document.spec();
        var parsed = NativeImportInput.readPrefix(bytes, spec);
        var input = parsed.rows();
        var references = NativeImportReferences.prepare(
            connection,
            owners,
            input,
            spec.path("columns")
        );
        var batch = new Batch(connection, dataset, scope, job, document, references);
        var rows = JSON.arrayNode();
        var errors = JSON.arrayNode();
        var sourceFields = new HashSet<String>();
        spec.path("columns").forEach(column ->
            sourceFields.add(column.path("sourceColumn").asText())
        );
        var unique = new HashSet<String>();
        int ordinal = 0,
            valid = 0;
        for (var row : input) {
            ordinal++;
            try {
                var values = values(row, spec, sourceFields, references);
                String tuple = NativeRowCodec.keyTuple(dataset.schema(), values);
                require(unique.add(tuple), "DUPLICATE_KEY");
                var matched = match(batch, values, tuple);
                rows.add(plan(batch, ordinal, values, matched));
                valid++;
            } catch (VclException failure) {
                if (errors.size() < NativeImportLimits.MAX_DISPLAYED_ERRORS) {
                    errors
                        .addObject()
                        .put("recordOrdinal", ordinal)
                        .put("code", failure.code())
                        .put("stage", "VALIDATION");
                }
            }
        }
        if (!parsed.complete()) {
            var incomplete = JSON.arrayNode();
            incomplete
                .addObject()
                .put("profile", INCOMPLETE_PROFILE)
                .put("reason", "ROW_LIMIT_REACHED");
            return new Validation(incomplete, errors, input.size(), valid, false);
        }
        if (document.importMode() == VclImportMode.STAGED_REPLACE && input.size() == valid) {
            rows.insert(0, NativeStageRows.manifest(connection, dataset, rows));
        }
        var pins = references.manifest();
        if (!pins.isEmpty()) {
            if (rows.isEmpty() || rows.get(0).has("document")) {
                rows.insertObject(0).put("profile", "native-import-references-1");
            }
            ((ObjectNode) rows.get(0)).set("references", pins);
        }
        return new Validation(rows, errors, input.size(), valid, true);
    }

    private static LinkedHashMap<UUID, JsonNode> values(
        JsonNode row,
        JsonNode spec,
        Set<String> sourceFields,
        NativeImportReferences references
    ) {
        var actual = new HashSet<String>();
        row.fieldNames().forEachRemaining(actual::add);
        require(actual.equals(sourceFields), "FORMAT_INVALID");
        var values = new LinkedHashMap<UUID, JsonNode>();
        for (var column : spec.path("columns")) {
            values.put(
                UUID.fromString(column.path("targetFieldId").asText()),
                NativeImportInput.convert(row, column, references)
            );
        }
        return values;
    }

    /** The stored row with the same key, or a new identity. */
    private static Matched match(
        Batch batch,
        LinkedHashMap<UUID, JsonNode> values,
        String tuple
    ) throws SQLException {
        var dataset = batch.dataset();
        try (
            var query = batch
                .connection()
                .prepareStatement(
                    "SELECT * FROM " +
                        NativeSqlLayout.identifier(new NativeSqlLayout(dataset).table()) +
                        " WHERE external_key=?"
                )
        ) {
            query.setString(1, VclCanonical.sha256(tuple));
            try (var found = query.executeQuery()) {
                if (found.next()) {
                    var previous = NativeRowCodec.read(found, dataset, dataset.schema().keys());
                    require(
                        tuple.equals(NativeRowCodec.keyTuple(dataset.schema(), previous.values())),
                        "KEY_IDENTITY_COLLISION"
                    );
                    require(
                        batch.document().importMode() != VclImportMode.ATOMIC_INSERT,
                        "DUPLICATE_KEY"
                    );
                    return new Matched(
                        previous.recordId(),
                        previous.recordVersion(),
                        found.getObject("created_at", OffsetDateTime.class).toInstant().toString()
                    );
                }
            }
        }
        return new Matched(UUID.randomUUID(), null, null);
    }

    private static ObjectNode plan(
        Batch batch,
        int ordinal,
        LinkedHashMap<UUID, JsonNode> values,
        Matched matched
    ) throws SQLException {
        var dataset = batch.dataset();
        var spec = batch.document().spec();
        var root = JSON.objectNode().put("language", "VCL/1").put("kind", "MUTATION");
        var mutation = root
            .putObject("spec")
            .put("mutationId", UUID.randomUUID().toString())
            .put("reviewId", batch.job().toString())
            .put(
                "operation",
                (matched.version() == null
                    ? VclMutationOperation.INSERT
                    : VclMutationOperation.UPDATE
                ).name()
            )
            .put("idempotencyKey", batch.job() + ":" + ordinal);
        if (matched.version() == null) {
            mutation.putNull("expectedRowVersion");
        } else {
            mutation.put("expectedRowVersion", matched.version());
        }
        mutation.set("target", spec.path("target"));
        mutation.set("targetPrecondition", spec.path("targetPrecondition"));
        var keys = mutation.putArray("key");
        var fields = mutation.putArray("values");
        for (UUID key : dataset.schema().keys()) {
            keys.addObject().put("fieldId", key.toString()).set("literal", values.get(key));
        }
        values.forEach((id, value) -> {
            if (!dataset.schema().keys().contains(id)) {
                fields.addObject().put("fieldId", id.toString()).set("literal", value);
            }
        });
        // The public UPDATE grammar requires a value. Key-only imports still have
        // a real matched row/version; validate its typed keys as INSERT and seal
        // the owner-resolved version separately for the internal batch transition.
        boolean keyOnlyMatch = matched.version() != null && fields.isEmpty();
        if (keyOnlyMatch) {
            mutation
                .put("operation", VclMutationOperation.INSERT.name())
                .putNull("expectedRowVersion");
        }
        String canonical = NativeMutationValidation.compile(
            batch.connection(),
            dataset,
            batch.scope(),
            NativeMutationValidation.PARSER.parse(root.toString()),
            matched.record(),
            batch.references()
        );
        var planned = JSON.objectNode()
            .put("recordId", matched.record().toString())
            .put("document", canonical);
        if (keyOnlyMatch) {
            planned.put("matchedRowVersion", matched.version());
        }
        if (matched.createdAt() != null) {
            planned.put("createdAt", matched.createdAt());
        }
        if (batch.document().importMode() == VclImportMode.STAGED_REPLACE) {
            NativeStageRows.version(planned);
        }
        return planned;
    }

    static boolean incomplete(JsonNode plan) {
        return INCOMPLETE_PROFILE.equals(plan.path(0).path("profile").asText());
    }

    static void recheck(
        Connection connection,
        NativeDataset dataset,
        String scope,
        JsonNode rows
    ) throws SQLException {
        var references = NativeImportReferences.recheck(connection, dataset, rows);
        for (var row : rows) {
            if (!row.has("document")) {
                continue;
            }
            var document = NativeMutationValidation.PARSER.parse(row.path("document").asText());
            String canonical = NativeMutationValidation.compile(
                connection,
                dataset,
                scope,
                document,
                UUID.fromString(row.path("recordId").asText()),
                references
            );
            require(canonical.equals(row.path("document").asText()), "IMPORT_INTEGRITY");
        }
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
