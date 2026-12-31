package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.ScalarDecimalPolicy;
import com.voltcanary.analytics.vcl.ScalarValue;
import com.voltcanary.analytics.vcl.VclIntervalUnionPlan;
import com.voltcanary.analytics.vcl.VclScalarEvaluator;
import com.voltcanary.analytics.vcl.VclSustainedPlan;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclLookupTemporalMode;
import com.voltcanary.vcl.VclRegistry;
import com.voltcanary.vcl.VclScalarCompiler;
import com.voltcanary.vcl.VclType;
import com.voltcanary.vcl.VclUnits;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Turns observations into operator rows along the lookups and filters before the operator. */
final class JournalInputRows {

    private JournalInputRows() {}

    record Input(VclCompilation.Node source, List<VclCompilation.Node> steps) {}

    static Input read(
        VclCompilation compilation,
        VclCompilation.Node operator,
        RulePreparedLookups prepared
    ) {
        var nodes = new HashMap<String, VclCompilation.Node>();
        compilation.graph().forEach(node -> nodes.put(node.id(), node));
        var lookups = new ArrayList<VclCompilation.Node>();
        var source = nodes.get(operator.inputs().get("events"));
        while (
            source != null &&
            (source.method() == VclGraphMethod.FILTER ||
                (prepared != null && source.method() == VclGraphMethod.LOOKUP_ASOF))
        ) {
            var temporal = source.config().path("temporal");
            if (
                VclLookupTemporalMode.INTERVAL_SPLIT.matches(temporal.path("mode")) &&
                (!temporal.path("startFieldId").equals(operator.config().path("startFieldId")) ||
                    !temporal.path("endFieldId").equals(operator.config().path("endFieldId")))
            ) {
                throw new VclException("INTERVAL_LOOKUP_BOUNDS_CHANGED", "");
            }
            lookups.addFirst(source);
            source = nodes.get(source.inputs().get("events"));
        }
        if (source == null || !(source.method() == VclGraphMethod.READ_STREAM)) {
            throw new VclException(
                operator.method() == VclGraphMethod.WINDOW_AGGREGATE
                    ? "WINDOW_DIRECT_JOURNAL_REQUIRED"
                    : "INTERVAL_DIRECT_JOURNAL_REQUIRED",
                ""
            );
        }
        return new Input(source, List.copyOf(lookups));
    }

    static Map<String, Function<VclIntervalUnionPlan.Row, ScalarValue>> filters(
        VclCompilation compilation,
        Input input,
        RuleOwnerMetadata owner,
        ScalarDecimalPolicy decimal
    ) {
        var filters = new HashMap<String, Function<VclIntervalUnionPlan.Row, ScalarValue>>();
        var units = VclUnits.standard();
        var registry = new VclRegistry(RuleCompilationSnapshot.PARSER);
        var compiler = new VclScalarCompiler(RuleCompilationSnapshot.PARSER, registry, units);
        var evaluator = new VclScalarEvaluator(units, registry.digest());
        for (var step : input.steps()) {
            if (!(step.method() == VclGraphMethod.FILTER)) {
                continue;
            }
            var fields = new LinkedHashMap<UUID, VclType>();
            step.fields().forEach((id, type) -> fields.put(UUID.fromString(id), type));
            var predicate = compiler.compile(
                step.config().path("predicate").toString(),
                fields,
                owner
            );
            filters.put(step.id(), row ->
                evaluator.evaluate(
                    predicate,
                    row.fields(),
                    decimal,
                    compilation.accessScopeDigest()
                )
            );
        }
        return Map.copyOf(filters);
    }

    static List<VclIntervalUnionPlan.Row> expand(
        RulePreparedLookups prepared,
        List<VclCompilation.Node> steps,
        VclSustainedPlan.Sample sample,
        int limit,
        StringBuilder fingerprints,
        Map<String, Function<VclIntervalUnionPlan.Row, ScalarValue>> filters
    ) {
        List<VclIntervalUnionPlan.Row> expanded = List.of(
            new VclIntervalUnionPlan.Row(sample.id(), sample.fields())
        );
        for (var step : steps) {
            var projected = new ArrayList<VclIntervalUnionPlan.Row>();
            for (var row : expanded) {
                var filter = filters.get(step.id());
                if (filter == null) {
                    projectIntervalLookup(
                        prepared,
                        step,
                        row,
                        sample.at(),
                        projected,
                        fingerprints,
                        limit
                    );
                } else {
                    var value = filter.apply(row);
                    if (value.isFailure()) {
                        throw new VclException(value.reason(), "");
                    }
                    if (value.status() == ScalarValue.Status.OK && !value.isNull()) {
                        if (value.literal().path("value").booleanValue()) {
                            projected.add(row);
                        }
                    } else {
                        projected.add(
                            new VclIntervalUnionPlan.Row(
                                row.observation(),
                                row.fields(),
                                ScalarValue.unknown(
                                    "INTERVAL_FILTER_UNKNOWN",
                                    List.of(row.observation())
                                )
                            )
                        );
                    }
                }
                if (projected.size() > limit) {
                    throw new VclException("INTERVAL_INPUT_LIMIT", "");
                }
            }
            expanded = projected;
        }
        return expanded;
    }

    private static void projectIntervalLookup(
        RulePreparedLookups prepared,
        VclCompilation.Node lookup,
        VclIntervalUnionPlan.Row row,
        Instant eventTime,
        List<VclIntervalUnionPlan.Row> projected,
        StringBuilder fingerprints,
        int limit
    ) {
        var wire = new LinkedHashMap<UUID, JsonNode>();
        row.fields().forEach((id, value) -> {
            if (value.status() == ScalarValue.Status.OK) {
                wire.put(id, value.literal());
            }
        });
        JsonNode result;
        try {
            result = prepared.lookup(lookup.id(), wire, eventTime);
        } catch (VclException unresolved) {
            if (
                !"ASOF_KEY_UNKNOWN".equals(unresolved.code()) &&
                !"ASOF_TIME_INVALID".equals(unresolved.code())
            ) {
                throw unresolved;
            }
            projected.add(mergeIntervalLookup(lookup, row, null, unresolved.code()));
            return;
        }
        fingerprints.append('\n').append(VclCanonical.sha256(VclCanonical.encode(result)));
        if (!result.has("segments")) {
            projected.add(mergeIntervalLookup(lookup, row, result, null));
            return;
        }
        var temporal = lookup.config().path("temporal");
        UUID start = UUID.fromString(temporal.path("startFieldId").textValue());
        UUID end = UUID.fromString(temporal.path("endFieldId").textValue());
        var segments = result.path("segments");
        if (segments.size() > limit - projected.size()) {
            throw new VclException("INTERVAL_INPUT_LIMIT", "");
        }
        for (var segment : segments) {
            String identity = String.join(
                "\n",
                row.observation().toString(),
                lookup.id(),
                segment.path("start").textValue(),
                segment.path("end").textValue()
            );
            UUID id = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
            var fields = new LinkedHashMap<>(row.fields());
            fields.put(start, intervalInstant(segment.path("start").textValue()));
            fields.put(end, intervalInstant(segment.path("end").textValue()));
            projected.add(
                mergeIntervalLookup(
                    lookup,
                    new VclIntervalUnionPlan.Row(id, fields, row.eligibility()),
                    segment,
                    null
                )
            );
        }
    }

    private static VclIntervalUnionPlan.Row mergeIntervalLookup(
        VclCompilation.Node lookup,
        VclIntervalUnionPlan.Row row,
        JsonNode outcome,
        String unresolved
    ) {
        var fields = new LinkedHashMap<>(row.fields());
        for (var field : lookup.config().path("select")) {
            UUID id = UUID.fromString(field.textValue());
            var literal =
                outcome == null ? null : outcome.path("row").path("values").get(field.textValue());
            ScalarValue value;
            if (outcome == null || ScalarValue.Status.UNKNOWN.matches(outcome.path("status"))) {
                value = ScalarValue.unknown(
                    unresolved == null ? outcome.path("reason").textValue() : unresolved,
                    List.of(row.observation())
                );
            } else {
                if (literal == null) {
                    throw new VclException("OWNER_SNAPSHOT_INVALID", "");
                }
                value = ScalarValue.known(RuleCompilationSnapshot.PARSER, literal.toString());
                var expected = lookup.fields().get(field.textValue());
                if (
                    !value.isNull() &&
                    (!expected.kind().name().equals(literal.path("type").textValue()) ||
                        (expected.kind() == VclType.Kind.DECIMAL &&
                            !expected.unit().equals(literal.path("unit").textValue())))
                ) {
                    throw new VclException("OWNER_SNAPSHOT_INVALID", "");
                }
            }
            var previous = fields.putIfAbsent(id, value);
            if (
                previous != null &&
                (previous.status() != ScalarValue.Status.OK ||
                    value.status() != ScalarValue.Status.OK ||
                    !previous.literal().equals(value.literal()))
            ) {
                fields.put(
                    id,
                    ScalarValue.unknown("ASOF_FIELD_CONFLICT", List.of(row.observation()))
                );
            }
        }
        return new VclIntervalUnionPlan.Row(row.observation(), fields, row.eligibility());
    }

    private static ScalarValue intervalInstant(String value) {
        return ScalarValue.known(
            RuleCompilationSnapshot.PARSER,
            JsonNodeFactory.instance
                .objectNode()
                .put("type", "INSTANT")
                .put("value", value)
                .toString()
        );
    }
}
