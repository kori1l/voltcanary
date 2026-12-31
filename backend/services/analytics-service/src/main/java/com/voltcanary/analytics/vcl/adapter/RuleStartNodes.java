package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The owner inputs and stateful operators that the compiled rule graph names. */
record RuleStartNodes(
    Set<SourceBindingSnapshots.Target> sources,
    Set<NativeDatasetSnapshots.Target> datasets,
    Set<UUID> policies,
    List<String> windows,
    List<String> intervals
) {
    private static final int MAX_OWNER_TARGETS = 16;

    static RuleStartNodes of(JsonNode graph) {
        var sourceTargets = new LinkedHashSet<SourceBindingSnapshots.Target>();
        var datasetTargets = new LinkedHashSet<NativeDatasetSnapshots.Target>();
        var policyIds = new LinkedHashSet<UUID>();
        var windowNodes = new ArrayList<String>();
        var intervalNodes = new ArrayList<String>();
        for (var node : graph) {
            switch (VclGraphMethod.parse(node.path("method"), "")) {
                case READ_STREAM -> sourceTargets.add(
                    new SourceBindingSnapshots.Target(
                        UUID.fromString(node.at("/config/bindingId").textValue()),
                        node.at("/config/schemaRevision").longValue()
                    )
                );
                case LOOKUP_ASOF -> datasetTargets.add(
                    new NativeDatasetSnapshots.Target(
                        UUID.fromString(node.at("/config/target/datasetId").textValue()),
                        node.at("/config/target/schemaRevision").longValue()
                    )
                );
                case EMIT_ALERT -> policyIds.add(
                    UUID.fromString(node.at("/config/evidencePolicyId").textValue())
                );
                case WINDOW_AGGREGATE -> windowNodes.add(node.path("id").textValue());
                case INTERVAL_UNION_WINDOW -> intervalNodes.add(node.path("id").textValue());
                default -> {
                }
            }
        }
        return new RuleStartNodes(
            sourceTargets,
            datasetTargets,
            policyIds,
            List.copyOf(windowNodes),
            List.copyOf(intervalNodes)
        );
    }

    void requireInputs(Set<SourceBindingSnapshots.Target> captured) {
        if (
            !sources.equals(captured) ||
            sources.isEmpty() ||
            sources.size() > MAX_OWNER_TARGETS ||
            datasets.size() > MAX_OWNER_TARGETS ||
            policies.size() != 1
        ) {
            throw new VclException("START_CHECKPOINT_CHANGED", "");
        }
    }
}
