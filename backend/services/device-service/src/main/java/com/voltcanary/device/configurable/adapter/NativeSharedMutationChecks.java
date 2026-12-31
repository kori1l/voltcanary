package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.source.SourceStatus;
import com.voltcanary.common.events.device.DeviceStatus;
import com.voltcanary.device.configurable.domain.NativeAccessAction;
import com.voltcanary.device.configurable.domain.NativeAccessGrantStatus;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.domain.NativeRowReview;
import com.voltcanary.device.configurable.domain.NativeSharedAccess;
import com.voltcanary.device.workspace.ResourceSubjectKind;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclMutationOperation;
import com.voltcanary.vcl.VclReferenceResourceKind;
import com.voltcanary.vcl.VclReferenceTarget;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;

final class NativeSharedMutationChecks {

    private NativeSharedMutationChecks() {}

    static void writer(NativeReadScope access) {
        if (access.policy() == null) {
            return;
        }
        require(access.policy().actions().stream().anyMatch(NativeAccessAction::mutating));
    }

    static void review(NativeReadScope access, NativeRowReview review) {
        if (access.policy() == null) {
            return;
        }
        access.target(review.datasetId());
        require(access.digest().equals(review.scopeDigest()));
    }

    static void fields(NativeReadScope access, NativeDataset dataset, VclDocument document) {
        if (access == null || access.policy() == null) {
            return;
        }
        access.target(dataset.schema().id());
        access.policy().validate(dataset);
        VclMutationOperation operation = document.mutationOperation();
        require(access.policy().actions().contains(NativeAccessAction.forMutation(operation)));
        for (var pair : document.spec().path("key")) {
            UUID id = UUID.fromString(pair.path("fieldId").asText());
            require(
                id.equals(dataset.recordIdFieldId()) || access.policy().readFields().contains(id)
            );
            if (operation == VclMutationOperation.INSERT) {
                require(access.policy().writeFields().contains(id));
            }
            if (id.equals(dataset.recordIdFieldId()) && !access.policy().allRows()) {
                require(
                    access.policy().permits(UUID.fromString(pair.at("/literal/value").asText()))
                );
            }
        }
        for (var pair : document.spec().path("values")) {
            require(
                access
                    .policy()
                    .writeFields()
                    .contains(UUID.fromString(pair.path("fieldId").asText()))
            );
        }
    }

    /** Applies after type checking but before row CAS/results can disclose an ungranted identity. */
    static void rows(
        Connection connection,
        NativeReadScope access,
        NativeDataset dataset,
        VclDocument document
    ) throws SQLException {
        if (access == null || access.policy() == null || access.policy().allRows()) {
            return;
        }
        require(document.mutationOperation() != VclMutationOperation.INSERT);
        var values = new LinkedHashMap<UUID, JsonNode>();
        document
            .spec()
            .path("key")
            .forEach(pair ->
                values.put(UUID.fromString(pair.path("fieldId").asText()), pair.path("literal"))
            );
        Object key = dataset.schema().keys().isEmpty()
            ? UUID.fromString(values.get(dataset.recordIdFieldId()).path("value").asText())
            : VclCanonical.sha256(NativeRowCodec.keyTuple(dataset.schema(), values));
        String condition = dataset.schema().keys().isEmpty() ? "record_id=?" : "external_key=?";
        try (
            var query = connection.prepareStatement(
                "SELECT record_id FROM " +
                    NativeSqlLayout.identifier(new NativeSqlLayout(dataset).table()) +
                    " WHERE " +
                    condition
            )
        ) {
            query.setObject(1, key);
            try (var row = query.executeQuery()) {
                require(row.next() && access.policy().permits(row.getObject(1, UUID.class)));
            }
        }
    }

    static void reference(
        Connection connection,
        NativeReadScope access,
        NativeDataset dataset,
        VclReferenceTarget target,
        UUID id,
        UUID created,
        VclMutationOperation operation
    ) throws SQLException {
        if (access == null || access.policy() == null) {
            return;
        }
        switch (target) {
            case VclReferenceTarget.Dataset reference -> datasetReference(
                connection,
                access,
                dataset,
                reference,
                id,
                created,
                operation
            );
            case VclReferenceTarget.Resource resource -> resourceReference(
                connection,
                access,
                dataset,
                resource.resourceKind(),
                id
            );
        }
    }

    private static void datasetReference(
        Connection connection,
        NativeReadScope access,
        NativeDataset dataset,
        VclReferenceTarget.Dataset reference,
        UUID id,
        UUID created,
        VclMutationOperation operation
    ) throws SQLException {
        UUID destination = reference.datasetId();
        if (destination.equals(dataset.schema().id())) {
            require(
                access.policy().permits(id) ||
                    (operation == VclMutationOperation.INSERT &&
                        access.policy().allRows() &&
                        id.equals(created))
            );
            return;
        }
        var grants = new ArrayList<UUID>();
        try (
            var query = connection.prepareStatement(
                "SELECT id,subject_kind,subject_id FROM cfg_native_access_grant WHERE account_id=? AND workspace_id=? AND dataset_id=? AND status=? ORDER BY id LIMIT ?"
            )
        ) {
            query.setObject(1, dataset.accountId());
            query.setObject(2, access.shared().workspace());
            query.setObject(3, destination);
            query.setString(4, NativeAccessGrantStatus.ACTIVE.name());
            query.setInt(5, NativeSharingLimits.GRANT_OVERFLOW_ROWS);
            int count = 0;
            try (var row = query.executeQuery()) {
                while (row.next()) {
                    require(++count <= NativeSharingLimits.MAX_ACTIVE_GRANTS);
                    UUID subject = row.getObject(3, UUID.class);
                    if (
                        (ResourceSubjectKind.fromWire(row.getString(2)) ==
                            ResourceSubjectKind.USER &&
                            subject.equals(access.shared().actor())) ||
                        (ResourceSubjectKind.fromWire(row.getString(2)) ==
                            ResourceSubjectKind.TEAM &&
                            access.membership().teams().contains(subject))
                    ) {
                        grants.add(row.getObject(1, UUID.class));
                    }
                }
            }
        }
        for (UUID grant : grants) {
            var context = new NativeSharedAccess(
                dataset.accountId(),
                access.shared().actor(),
                access.shared().workspace(),
                destination,
                grant
            );
            var permitted = NativeWorkspaceGrantScope.load(
                connection,
                context,
                access.membership()
            );
            if (permitted.policy().permits(id)) {
                return;
            }
        }
        throw new VclException("DATA_ACCESS_DENIED", "");
    }

    private static void resourceReference(
        Connection connection,
        NativeReadScope access,
        NativeDataset dataset,
        VclReferenceResourceKind resourceKind,
        UUID id
    ) throws SQLException {
        require(access.resources() != null);
        if (resourceKind == VclReferenceResourceKind.DEVICE) {
            require(access.resources().deviceIds().contains(id));
            return;
        }
        require(resourceKind == VclReferenceResourceKind.SOURCE);
        try (
            var query = connection.prepareStatement(
                "SELECT s.device_id FROM data_sources s JOIN devices d ON d.id=s.device_id WHERE d.account_id=? AND s.id=? AND s.status<>? AND d.status<>?"
            )
        ) {
            query.setObject(1, dataset.accountId());
            query.setObject(2, id);
            query.setString(3, SourceStatus.REVOKED.name());
            query.setString(4, DeviceStatus.DECOMMISSIONED.name());
            try (var row = query.executeQuery()) {
                require(
                    row.next() &&
                        access.resources().deviceIds().contains(row.getObject(1, UUID.class))
                );
            }
        }
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new VclException("DATA_ACCESS_DENIED", "");
        }
    }
}
