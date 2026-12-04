package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.LookupPin;
import com.voltcanary.analytics.vcl.adapter.RuleCompilationSnapshot.LookupSelection;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclMetadata;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Prepares exact historical projections against owner-verified sealed manifests. */
final class RuleLookupPreparation {

    record Prepared(com.voltcanary.vcl.VclCompilation compilation, Map<String, LookupPin> pins) {
        Prepared {
            pins = Map.copyOf(pins);
        }
    }

    private final com.voltcanary.vcl.VclDocument document;
    private final AutomationGrantSnapshot grant;
    private final NativeDatasetSnapshot datasets;
    private final String scope;
    private final String ownerScope;
    private final Runnable reauthorize;
    private final Runnable reauthorizePrepared;
    private final java.util.function.BiFunction<java.util.Set<UUID>, String, VclMetadata> metadata;

    RuleLookupPreparation(
        com.voltcanary.vcl.VclDocument document,
        AutomationGrantSnapshot grant,
        NativeDatasetSnapshot datasets,
        String scope,
        String ownerScope,
        Runnable reauthorize,
        Runnable reauthorizePrepared,
        java.util.function.BiFunction<java.util.Set<UUID>, String, VclMetadata> metadata
    ) {
        this.document = document;
        this.grant = grant;
        this.datasets = datasets;
        this.scope = scope;
        this.ownerScope = ownerScope;
        this.reauthorize = reauthorize;
        this.reauthorizePrepared = reauthorizePrepared;
        this.metadata = metadata;
    }

    Prepared prepare(
        VclCompiler compiler,
        NativeAsOfOwner owner,
        NativeAsOfOwner.Transport transport,
        Map<String, LookupSelection> selections
    ) {
        var pins = new java.util.TreeMap<String, LookupPin>();
        var preparedDatasets = new HashSet<UUID>();
        long deadline = RuleCompilationSnapshot.referenceReadDeadline();
        reauthorize.run();
        for (var declaration : document.spec().path("nodes")) {
            if (!VclGraphMethod.LOOKUP_ASOF.matches(declaration.path("method"))) continue;
            String nodeId = declaration.path("id").textValue();
            var selection = selections.get(nodeId);
            if (selection == null || datasets == null) throw new VclException(
                "ASOF_SNAPSHOT_REQUIRED",
                ""
            );
            var config = declaration.path("config");
            var target = config.path("target");
            UUID dataset = UUID.fromString(target.path("datasetId").textValue());
            long revision = target.path("schemaRevision").longValue();
            var query = selection.query().spec();
            if (!target.equals(query.path("target"))) throw new VclException(
                "ASOF_PROJECTION_CONFLICT",
                ""
            );
            var keys = new ArrayList<UUID>();
            config
                .path("keyPairs")
                .forEach(pair -> keys.add(UUID.fromString(pair.path("recordFieldId").textValue())));
            var expected = new HashSet<>(keys);
            expected.add(selection.intervalField());
            config
                .path("select")
                .forEach(field -> expected.add(UUID.fromString(field.textValue())));
            var selected = new HashSet<UUID>();
            query.path("select").forEach(field -> selected.add(UUID.fromString(field.textValue())));
            if (!expected.equals(selected)) throw new VclException("ASOF_PROJECTION_CONFLICT", "");
            grant.requireFields(
                VclMetadata.Resource.DATASET,
                dataset,
                revision,
                List.copyOf(selected)
            );
            var description = datasets
                .description(dataset, revision)
                .orElseThrow(() -> new VclException("DATASET_UNAVAILABLE", ""));
            var manifest = owner.inspect(
                transport,
                selection.query(),
                selection.intervalField(),
                keys,
                deadline
            );
            if (
                !description.schemaDigest().equals(manifest.path("schemaDigest").textValue()) ||
                !ownerScope.equals(manifest.path("accessScopeDigest").textValue())
            ) {
                throw new VclException("METADATA_SNAPSHOT_CHANGED", "");
            }
            if (
                pins.putIfAbsent(nodeId, new LookupPin(selection, manifest)) != null
            ) throw new VclException("ASOF_PROJECTION_CONFLICT", "");
            preparedDatasets.add(dataset);
        }
        if (pins.isEmpty() || !pins.keySet().equals(selections.keySet())) throw new VclException(
            "ASOF_OPERATOR_REQUIRED",
            ""
        );
        var manifestSet = JsonNodeFactory.instance.objectNode();
        pins.forEach((id, pin) ->
            manifestSet
                .putObject(id)
                .put("intervalField", pin.selection().intervalField().toString())
                .set("manifest", pin.manifest())
        );
        String lookupScope = VclCanonical.sha256(
            scope + "\nRULE_ASOF/1\n" + VclCanonical.encode(manifestSet)
        );
        var compiled = compiler.compile(document, metadata.apply(preparedDatasets, lookupScope));
        reauthorizePrepared.run();
        return new Prepared(compiled, pins);
    }
}
