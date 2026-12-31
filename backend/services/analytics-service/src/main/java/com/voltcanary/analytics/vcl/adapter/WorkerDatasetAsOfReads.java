package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.security.VclWorkerOperation;
import com.voltcanary.common.security.VclWorkerRequestMethod;
import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import com.voltcanary.vcl.VclCompilation;
import com.voltcanary.vcl.VclDatasetDescription;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclGraphMethod;
import com.voltcanary.vcl.VclLookupTemporalMode;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclQueryReadMode;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Exact signed as-of reads for graph-declared native lookup projections only. */
@Component
public final class WorkerDatasetAsOfReads {

    private enum Request {
        MANIFEST(VclWorkerOperation.DATASET_ASOF_MANIFEST, "query-asof-manifest"),
        POINT(VclWorkerOperation.DATASET_ASOF, "query-asof"),
        SPLIT(VclWorkerOperation.DATASET_ASOF_SPLIT, "query-asof-split");

        private final VclWorkerOperation operation;
        private final String route;

        Request(VclWorkerOperation operation, String route) {
            this.operation = operation;
            this.route = route;
        }
    }

    private final JdbcRuleDeployments deployments;
    private final ConfigurableOwnerReads reads;
    private final VclWorkerAssertion signer;
    private final WorkerSourceCaptureReads metadata;
    private final NativeAsOfOwner asOf;

    public WorkerDatasetAsOfReads(
        JdbcRuleDeployments deployments,
        RestClient.Builder builder,
        AnalyticsDownstreamProperties properties,
        VclWorkerIdentityProperties identity,
        WorkerSourceCaptureReads metadata,
        NativeAsOfOwner asOf
    ) {
        this.deployments = deployments;
        var target = properties.getDeviceService();
        reads = new ConfigurableOwnerReads(builder, target.getBaseUrl(), target.getTimeout());
        signer = identity.forAudience("device-service");
        this.metadata = metadata;
        this.asOf = asOf;
    }

    public JsonNode inspect(
        UUID account,
        UUID epoch,
        VclDocument query,
        UUID intervalField,
        List<UUID> keyFields,
        long deadline
    ) {
        return asOf.inspect(transport(account, epoch), query, intervalField, keyFields, deadline);
    }

    public JsonNode lookup(
        UUID account,
        UUID epoch,
        VclCompilation.Node node,
        VclDocument query,
        UUID intervalField,
        Map<UUID, JsonNode> eventFields,
        Instant eventTime,
        JsonNode expectedManifest,
        long deadline
    ) {
        return asOf.lookup(
            transport(account, epoch),
            node,
            query,
            intervalField,
            eventFields,
            eventTime,
            expectedManifest,
            deadline
        );
    }

    NativeAsOfOwner.Transport transport(UUID account, UUID epoch) {
        if (signer == null) {
            throw new VclException("WORKER_IDENTITY_UNAVAILABLE", "");
        }
        if (account == null || epoch == null) {
            throw new VclException("WORKER_TARGET_INVALID", "");
        }
        return new NativeAsOfOwner.Transport() {
            public byte[] manifest(UUID dataset, byte[] body, long deadline) {
                return read(account, epoch, dataset, body, deadline, Request.MANIFEST);
            }

            public byte[] rows(UUID dataset, byte[] body, long deadline, boolean split) {
                return read(
                    account,
                    epoch,
                    dataset,
                    body,
                    deadline,
                    split ? Request.SPLIT : Request.POINT
                );
            }
        };
    }

    private byte[] read(
        UUID account,
        UUID epoch,
        UUID dataset,
        byte[] body,
        long deadline,
        Request requestKind
    ) {
        if (System.nanoTime() - deadline >= 0) {
            throw new VclException("OWNER_SNAPSHOT_EXPIRED", "");
        }
        var active = deployments
            .find(account, epoch)
            .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""));
        if (
            !active.acceptsExistingWork() &&
            !(active.permitsOwnerInspection() && requestKind == Request.MANIFEST)
        ) {
            throw new VclException("DEPLOYMENT_INACTIVE", "");
        }
        var bundle = deployments.bundle(active);
        var request = new VclParser().readJson(body);
        var query = new VclParser().parse(request.path("document").toString());
        if (
            query.kind() != VclDocument.Kind.QUERY ||
            !dataset.toString().equals(query.spec().at("/target/datasetId").textValue()) ||
            query.queryReadMode() != VclQueryReadMode.SNAPSHOT
        ) {
            throw new VclException("ASOF_SNAPSHOT_REQUIRED", "");
        }
        long revision = query.spec().at("/target/schemaRevision").longValue();
        var compiled = bundle.json().path("compilation");
        if (!declared(compiled, dataset, revision, request, query, requestKind)) {
            throw new VclException("WORKER_DATASET_NOT_PINNED", "");
        }
        VclDatasetDescription before = metadata.datasetDescription(
            account,
            epoch,
            dataset,
            revision
        );
        var path = "/internal/vcl/datasets/" + dataset + "/" + requestKind.route;
        var assertion = signer.sign(
            new VclWorkerAssertion.Scope(
                active.actor(),
                account,
                active.rule(),
                epoch,
                active.grant(),
                dataset,
                requestKind.operation,
                VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.POST, path, body)
            ),
            VclWorkerAssertion.DEFAULT_LIFETIME_SECONDS
        );
        byte[] result = fetch(assertion, dataset, body, deadline, requestKind);
        requireManifest(result, requestKind, dataset, before, revision);
        var after = metadata.datasetDescription(account, epoch, dataset, revision);
        if (
            !before.schemaDigest().equals(after.schemaDigest()) ||
            !before.accessScopeDigest().equals(after.accessScopeDigest()) ||
            !before.generation().equals(after.generation())
        ) {
            throw new VclException("METADATA_SNAPSHOT_CHANGED", "");
        }
        if (
            !active.equals(
                deployments
                    .find(account, epoch)
                    .orElseThrow(() -> new VclException("DEPLOYMENT_UNAVAILABLE", ""))
            )
        ) {
            throw new VclException("DEPLOYMENT_CHANGED", "");
        }
        return result;
    }

    private byte[] fetch(
        String assertion,
        UUID dataset,
        byte[] body,
        long deadline,
        Request requestKind
    ) {
        try {
            return switch (requestKind) {
                case MANIFEST -> reads.workerDatasetAsOfManifest(
                    assertion,
                    dataset,
                    body,
                    deadline
                );
                case POINT, SPLIT -> reads.workerDatasetAsOf(
                    assertion,
                    dataset,
                    body,
                    deadline,
                    requestKind == Request.SPLIT
                );
            };
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        }
    }

    /** The answer must describe the same schema, scope and generation as the owner metadata. */
    private static void requireManifest(
        byte[] result,
        Request requestKind,
        UUID dataset,
        VclDatasetDescription before,
        long revision
    ) {
        var response = new VclParser().readJson(result);
        var manifest = requestKind == Request.MANIFEST ? response : response.path("readManifest");
        if (
            !dataset.toString().equals(manifest.path("datasetId").textValue()) ||
            revision != manifest.path("schemaRevision").longValue() ||
            !before.schemaDigest().equals(manifest.path("schemaDigest").textValue()) ||
            !before.accessScopeDigest().equals(manifest.path("accessScopeDigest").textValue()) ||
            !before.generation().toString().equals(manifest.path("generation").textValue())
        ) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private static boolean declared(
        JsonNode compilation,
        UUID dataset,
        long revision,
        JsonNode request,
        VclDocument query,
        Request requestKind
    ) {
        var selected = ids(query.spec().path("select"));
        var interval = request.path("intervalFieldId").textValue();
        if (interval == null) {
            return false;
        }
        for (var node : compilation.path("graph")) {
            if (!VclGraphMethod.LOOKUP_ASOF.matches(node.path("method"))) {
                continue;
            }
            var config = node.path("config");
            if (
                !dataset.toString().equals(config.at("/target/datasetId").textValue()) ||
                revision != config.at("/target/schemaRevision").longValue()
            ) {
                continue;
            }
            VclLookupTemporalMode mode;
            try {
                mode = VclLookupTemporalMode.fromWire(config.at("/temporal/mode").textValue());
            } catch (IllegalArgumentException failure) {
                continue;
            }
            if (
                (requestKind == Request.POINT && mode != VclLookupTemporalMode.EVENT_TIME) ||
                (requestKind == Request.SPLIT && mode != VclLookupTemporalMode.INTERVAL_SPLIT)
            ) {
                continue;
            }
            var keys = new HashSet<String>();
            config.path("keyPairs").forEach(pair -> keys.add(pair.path("recordFieldId").asText()));
            var providedKeys = new HashSet<String>();
            if (request.has("keyFieldIds")) {
                request.path("keyFieldIds").forEach(id -> providedKeys.add(id.asText()));
            } else {
                request.path("keys").forEach(key -> providedKeys.add(key.path("fieldId").asText()));
            }
            var projection = ids(config.path("select"));
            projection.addAll(keys);
            projection.add(interval);
            if (keys.equals(providedKeys) && selected.equals(projection)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> ids(JsonNode values) {
        var result = new HashSet<String>();
        values.forEach(value -> result.add(value.asText()));
        return result;
    }
}
