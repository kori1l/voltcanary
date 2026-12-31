package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.vcl.VclMetadata;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The owner resources that the compiler may read, limited to the captured pins and grants. */
final class RuleOwnerMetadata implements VclMetadata {

    private final RuleCompilationSnapshot owners;
    private final Set<UUID> preparedDatasets;
    private final String compilationScope;

    RuleOwnerMetadata(
        RuleCompilationSnapshot owners,
        Set<UUID> preparedDatasets,
        String compilationScope
    ) {
        this.owners = owners;
        this.preparedDatasets = Set.copyOf(preparedDatasets);
        this.compilationScope = compilationScope;
    }

    void reauthorizeInputs() {
        owners.reauthorize(!preparedDatasets.isEmpty());
    }

    @Override
    public String accessScopeDigest() {
        reauthorizeInputs();
        return compilationScope;
    }

    @Override
    public Optional<Snapshot> dataset(UUID id, long revision) {
        if (
            owners.datasets == null ||
            !owners.datasetTargets.contains(new NativeDatasetSnapshots.Target(id, revision))
        ) {
            return Optional.empty();
        }
        reauthorizeInputs();
        var value = preparedDatasets.contains(id)
            ? owners.datasets.sealedSchema(id, revision)
            : owners.datasets.dataset(id, revision);
        value.ifPresent(snapshot -> requireFields(Resource.DATASET, snapshot));
        if (!preparedDatasets.contains(id)) {
            return value;
        }
        return value.map(snapshot -> {
            var definition = (ObjectNode) snapshot.definition();
            definition.remove(List.of("generation", "dataVersion"));
            definition.putObject("runtimeProjection").put("supportsAsOf", true);
            return new Snapshot(id, revision, definition);
        });
    }

    @Override
    public Optional<Snapshot> binding(UUID id, long revision) {
        var target = new SourceBindingSnapshots.Target(id, revision);
        if (!owners.bindingTargets.contains(target)) {
            return Optional.empty();
        }
        reauthorizeInputs();
        var owner = owners.journals.isEmpty() ? owners.bindings : owners.journals.get(target);
        var value = owner.binding(id, revision);
        value.ifPresent(snapshot -> requireFields(Resource.BINDING, snapshot));
        return value;
    }

    @Override
    public boolean permits(Resource kind, UUID id) {
        reauthorizeInputs();
        return (
            (kind == Resource.EXECUTION_GRANT && owners.grantPin.id().equals(id)) ||
            (kind == Resource.EVIDENCE_POLICY && owners.policyPin.id().equals(id))
        );
    }

    private void requireFields(Resource kind, Snapshot snapshot) {
        // read_stream exposes the entire source schema. No field may enter the IR outside the
        // exact grant.
        // This initial profile requires all exposed schema fields, including lookup schema
        // fields.
        var fields = new ArrayList<UUID>();
        for (var field : snapshot.definition().path("fields")) {
            fields.add(UUID.fromString(field.path("id").asText()));
        }
        owners.grant.requireFields(kind, snapshot.id(), snapshot.revision(), fields);
    }
}
