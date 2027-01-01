package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.device.configurable.domain.NativeImport;
import com.voltcanary.device.configurable.domain.NativeImportLimits;
import com.voltcanary.device.configurable.domain.NativeImportProgress;
import com.voltcanary.device.configurable.domain.NativeImportProgressState;
import com.voltcanary.device.configurable.domain.NativeImportReviewState;
import com.voltcanary.device.configurable.domain.NativeImportSaved;
import com.voltcanary.device.configurable.domain.NativeImportStatus;
import com.voltcanary.vcl.VclCanonical;
import com.voltcanary.vcl.VclDocument;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclImportMode;
import com.voltcanary.vcl.VclMutationOperation;
import com.voltcanary.vcl.VclParser;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Saved import jobs: the locked row, the limit of active jobs and the view shown for review. */
final class NativeImportJobs {

    private static final VclParser PARSER = new VclParser();

    private NativeImportJobs() {}

    static UUID jobDataset(
        Connection connection,
        UUID account,
        UUID actor,
        UUID id
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT dataset_id FROM cfg_import_job WHERE id=? AND account_id=? AND actor_id=?"
            )
        ) {
            query.setObject(1, id);
            query.setObject(2, account);
            query.setObject(3, actor);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "IMPORT_UNAVAILABLE");
                return rows.getObject(1, UUID.class);
            }
        }
    }

    static NativeImportSaved job(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID id
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                "SELECT * FROM cfg_import_job WHERE id=? AND account_id=? AND actor_id=? AND dataset_id=? FOR UPDATE"
            )
        ) {
            query.setObject(1, id);
            query.setObject(2, account);
            query.setObject(3, actor);
            query.setObject(4, dataset);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "IMPORT_UNAVAILABLE");
                return new NativeImportSaved(
                    rows.getString("idempotency_key"),
                    rows.getString("scope_digest"),
                    rows.getString("document_digest"),
                    rows.getString("canonical_document"),
                    rows.getString("review_digest"),
                    rows.getString("canonical_plan"),
                    rows.getString("plan_digest"),
                    NativeImportReviewState.fromStored(rows.getString("status")),
                    rows.getString("errors_json"),
                    rows.getString("result_json"),
                    rows.getObject("expires_at", OffsetDateTime.class).toInstant(),
                    rows.getInt("total_rows"),
                    rows.getInt("valid_rows")
                );
            }
        }
    }

    static NativeImport view(
        Connection connection,
        UUID account,
        UUID actor,
        UUID dataset,
        UUID id
    ) throws SQLException {
        var saved = job(connection, account, actor, dataset, id);
        NativeImportIntegrity.verify(id, account, actor, saved);
        int total = saved.totalRows(),
            valid = saved.validRows();
        require(
            VclCanonical.sha256(saved.canonicalDocument()).equals(saved.documentDigest()) &&
                VclCanonical.sha256(saved.canonicalPlan()).equals(saved.planDigest()),
            "IMPORT_INTEGRITY"
        );
        var document = PARSER.parse(saved.canonicalDocument());
        var plan = NativeImportPlans.decode(saved.canonicalPlan());
        boolean complete = !NativeImportPlans.incomplete(plan);
        var diff = diff(document, plan);
        var progress = NativeImportChunks.progress(connection, id);
        diff.put("idempotencyKey", saved.idempotencyKey());
        NativeImportStatus status =
            progress == null ? saved.status().toStatus() : progress.status().toStatus();
        require(
            complete || (saved.status() == NativeImportReviewState.REJECTED && progress == null),
            "IMPORT_INTEGRITY"
        );
        return new NativeImport(
            id,
            dataset,
            status,
            saved.expiresAt(),
            saved.reviewDigest(),
            complete ? total : null,
            total,
            complete ? 0 : null,
            valid,
            total - valid,
            complete,
            total - valid > NativeImportLimits.MAX_DISPLAYED_ERRORS,
            PARSER.readJson(saved.errorsJson().getBytes(StandardCharsets.UTF_8)),
            saved.resultJson() == null ? null : NativeImportChunks.result(saved.resultJson()),
            diff,
            progress,
            complete ? outcome(progress) : plan.path(0).path("reason").asText()
        );
    }

    private static String outcome(NativeImportProgress progress) {
        return progress == null ? null : progress.outcomeCode();
    }

    /** What the reviewed plan will change, without the values of the rows. */
    private static ObjectNode diff(VclDocument document, JsonNode plan) {
        int inserts = 0,
            updates = 0;
        for (var row : plan) {
            if (!row.has("document")) {
                continue;
            }
            if (
                !row.has("matchedRowVersion") &&
                VclMutationOperation.fromWire(
                    NativeImportPlans.payload(row.path("document").asText(), false)
                        .at("/spec/operation")
                        .asText()
                ) == VclMutationOperation.INSERT
            ) {
                inserts++;
            } else {
                updates++;
            }
        }
        var diff = JsonNodeFactory.instance
            .objectNode()
            .put("profile", "native-atomic-import-1")
            .put("mode", document.spec().path("mode").asText())
            .put("inserts", inserts)
            .put("updates", updates)
            .put("deletes", 0);
        diff.set("target", document.spec().path("target"));
        diff.set("targetPrecondition", document.spec().path("targetPrecondition"));
        diff.set("artifactId", document.spec().path("artifactId"));
        diff.set("artifactSha256", document.spec().path("artifactSha256"));
        diff.set("mappingRevision", document.spec().path("mappingRevision"));
        var mapping = diff.putObject("mapping");
        mapping.set("format", document.spec().path("format"));
        mapping.set("columns", document.spec().path("columns"));
        addReferences(diff, plan);
        addReplacement(diff, document, plan);
        return diff;
    }

    private static void addReferences(ObjectNode diff, JsonNode plan) {
        if (!plan.isEmpty() && plan.get(0).has("references")) {
            var readSet = diff.putArray("referenceReadSet");
            for (var pin : plan.get(0).path("references")) {
                ObjectNode summary = pin.deepCopy();
                summary.remove("records");
                summary.put("resolvedRecords", pin.path("records").size());
                readSet.add(summary);
            }
        }
    }

    private static void addReplacement(ObjectNode diff, VclDocument document, JsonNode plan) {
        if (
            document.importMode() == VclImportMode.STAGED_REPLACE &&
            !plan.isEmpty() &&
            plan.get(0).has("removed")
        ) {
            diff.put("profile", NativeImportLimits.REPLACEMENT_PROFILE).put(
                "deletes",
                plan.get(0).path("removed").size()
            );
            diff.set("removed", plan.get(0).path("removed"));
            diff.set("generation", plan.get(0).path("generation"));
        }
    }

    static void requireCapacity(
        Connection connection,
        UUID account,
        Instant now
    ) throws SQLException {
        try (
            var query = connection.prepareStatement(
                """
                SELECT COUNT(*) FROM (
                    SELECT 1 FROM cfg_import_job j
                    LEFT JOIN cfg_import_progress p ON p.job_id=j.id
                    WHERE j.account_id=? AND (p.status=?
                        OR (p.job_id IS NULL AND j.status=? AND j.expires_at>?))
                    LIMIT ?
                ) active_jobs
                """
            )
        ) {
            query.setObject(1, account);
            query.setString(2, NativeImportProgressState.RUNNING.name());
            query.setString(3, NativeImportReviewState.PREPARED.name());
            query.setObject(4, time(now));
            query.setInt(5, NativeImportLimits.MAX_ACTIVE_IMPORTS);
            requireQuota(query, NativeImportLimits.MAX_ACTIVE_IMPORTS);
        }
    }

    static void requireQuota(PreparedStatement query, int limit) throws SQLException {
        try (var rows = query.executeQuery()) {
            rows.next();
            require(rows.getLong(1) < limit, "IMPORT_QUOTA");
        }
    }

    private static OffsetDateTime time(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new VclException(code, "");
        }
    }
}
