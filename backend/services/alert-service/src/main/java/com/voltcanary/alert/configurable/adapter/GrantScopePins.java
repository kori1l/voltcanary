package com.voltcanary.alert.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.vcl.VclDatasetDescription;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Collects the owner state of every resource in a grant. All resources need the same owner scope. */
@RequiredArgsConstructor
final class GrantScopePins {

    private static final String RESOURCE_OWNER = "device-service";

    private enum ResourceKind {
        SOURCE_BINDING,
        DATASET,
    }

    private final ArrayNode pins = JsonNodeFactory.instance.arrayNode();
    private final UUID actor;
    private final UUID account;
    private String ownerScope;

    JsonNode json() {
        return pins;
    }

    void addSource(AutomationGrantScope.Resource target, VclSourceBindingDescription value) {
        if (
            !actor.equals(value.actorId()) ||
            !account.equals(value.accountId()) ||
            !target.id().equals(value.id()) ||
            value.schemaRevision() != target.schemaRevision()
        ) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
        if (!value.sourceActive() || value.schemaRevision() != value.currentSchemaRevision()) {
            throw new VclException("GRANT_SCOPE_CHANGED", "");
        }
        if (ownerScope != null && !ownerScope.equals(value.accessScopeDigest())) {
            throw new VclException("GRANT_SCOPE_CHANGED", "");
        }
        ownerScope = value.accessScopeDigest();
        requireFields(target, fields(value.definition()));
        pins.addObject()
            .put("owner", RESOURCE_OWNER)
            .put("kind", ResourceKind.SOURCE_BINDING.name())
            .put("resourceId", target.id().toString())
            .put("resourceRevision", target.schemaRevision())
            .put("schemaRevision", target.schemaRevision())
            .put("snapshotId", value.snapshotId().toString())
            .put("accessScopeDigest", value.accessScopeDigest())
            .put("definitionDigest", value.definitionDigest())
            .put("sourceStateDigest", value.sourceStateDigest())
            .putNull("checkpoint");
    }

    void addDataset(AutomationGrantScope.Resource target, VclDatasetDescription value) {
        if (
            !target.id().equals(value.id()) ||
            target.schemaRevision() != value.schemaRevision() ||
            !value.accessScopeDigest().equals(ownerScope)
        ) {
            throw new VclException("GRANT_SCOPE_CHANGED", "");
        }
        var allowed = fields(value.definition());
        allowed.add(
            UUID.fromString(value.definition().at("/systemFields/recordIdFieldId").asText())
        );
        requireFields(target, allowed);
        pins.addObject()
            .put("owner", RESOURCE_OWNER)
            .put("kind", ResourceKind.DATASET.name())
            .put("resourceId", target.id().toString())
            .put("resourceRevision", target.schemaRevision())
            .put("schemaRevision", target.schemaRevision())
            .put("accessScopeDigest", value.accessScopeDigest())
            .put("schemaDigest", value.schemaDigest())
            .put("generation", value.generation().toString())
            .putNull("snapshotId")
            .putNull("checkpoint");
    }

    private static Set<UUID> fields(JsonNode definition) {
        var fields = new HashSet<UUID>();
        definition
            .path("fields")
            .forEach(field -> fields.add(UUID.fromString(field.path("id").asText())));
        return fields;
    }

    private static void requireFields(AutomationGrantScope.Resource target, Set<UUID> allowed) {
        if (!allowed.containsAll(target.fieldIds())) {
            throw new VclException("GRANT_FIELD_UNAVAILABLE", "");
        }
    }
}
