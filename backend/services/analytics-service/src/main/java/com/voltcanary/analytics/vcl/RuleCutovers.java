package com.voltcanary.analytics.vcl;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reviewed operations on configurable rules, each made with the authority of its owner. */
public interface RuleCutovers {
    JsonNode circleDependencies(String authorization, UUID actor, UUID id, long revision);

    RuleStartCheckpoint preview(String authorization, UUID actor, Preview preview);

    SessionPreview previewSession(String authorization, UUID actor, SessionPreviewRequest request);

    CompilationReceipt compile(String authorization, UUID actor, byte[] body);

    WindowPreview previewWindow(String authorization, UUID actor, WindowPreviewRequest request);

    WindowComparison compareWindows(
        String authorization,
        UUID actor,
        WindowComparisonRequest request
    );

    HistoricalMeasure readHistoricalMeasure(
        String authorization,
        UUID actor,
        HistoricalMeasureRequest request
    );

    HistoricalMeasurePage listHistoricalMeasures(
        String authorization,
        UUID actor,
        HistoricalMeasurePageRequest request
    );

    DeployedRuleCheckpoint deployedRuleCheckpoint(
        String authorization,
        UUID actor,
        DeployedRuleRequest request
    );

    HistoricalWindowComparison compareHistoricalWindow(
        String authorization,
        UUID actor,
        HistoricalWindowComparisonRequest request
    );

    WindowCorrection publishHistoricalWindow(
        String authorization,
        UUID actor,
        WindowCorrectionRequest request
    );

    RuleDeployment apply(
        String authorization,
        UUID actor,
        UUID reviewId,
        RuleStartCheckpoint checkpoint
    );

    RuleDeployment pause(String authorization, UUID actor, UUID reviewId);

    record Lookup(String query, UUID intervalField) {}

    record CompilationReceipt(UUID bundleId, String bundleDigest, RuleStartCheckpoint checkpoint) {}

    record Preview(
        UUID account,
        UUID bundle,
        Instant from,
        Instant boundary,
        List<RuleStartCheckpoint.SourceProof> proofs,
        Map<String, Lookup> lookups
    ) {}

    record WindowComparisonRequest(
        UUID account,
        UUID bundle,
        String node,
        String subjectLiteral,
        Instant from,
        Instant until,
        Map<String, Lookup> original,
        Map<String, Lookup> corrected
    ) {}

    record ComparedWindow(
        String inputDigest,
        String status,
        String reason,
        JsonNode literal,
        List<UUID> evidence,
        Map<String, String> referenceManifestDigests
    ) {}

    record WindowComparison(
        String sourceCutDigest,
        ComparedWindow original,
        ComparedWindow corrected
    ) {}

    record WindowPreviewRequest(
        UUID account,
        UUID bundle,
        RuleStartCheckpoint checkpoint,
        String node,
        String subjectLiteral,
        Instant from,
        Instant until
    ) {}

    record WindowPreview(String sourceCutDigest, ComparedWindow result) {}

    record SessionPreviewRequest(
        UUID account,
        UUID bundle,
        RuleStartCheckpoint checkpoint,
        String node,
        UUID circle,
        String subjectLiteral,
        String occurrenceLiteral,
        Instant from,
        Instant until,
        UUID proof
    ) {}

    record SessionPreview(
        String checkpoint,
        String status,
        String reason,
        JsonNode literal,
        VclWindowPlan.Window sessionWindow,
        UUID entry,
        UUID exit,
        UUID firstWitness,
        UUID lastWitness,
        List<UUID> positionWitnesses,
        List<UUID> evidence,
        String coverageDigest
    ) {}

    record HistoricalWindowComparisonRequest(
        UUID account,
        UUID epoch,
        UUID measure,
        Map<String, Lookup> corrected
    ) {}

    record HistoricalMeasureRequest(UUID account, UUID epoch, UUID measure) {}

    record HistoricalMeasurePageRequest(UUID account, UUID epoch, UUID after) {}

    record HistoricalMeasureChoice(
        UUID measure,
        String node,
        String from,
        String until,
        String status
    ) {}

    record HistoricalMeasurePage(List<HistoricalMeasureChoice> items, UUID nextAfter) {}

    record DeployedRuleRequest(UUID account, UUID epoch) {}

    record DeployedRuleCheckpoint(
        UUID rule,
        UUID epoch,
        String state,
        CompilationReceipt compilation
    ) {}

    record HistoricalMeasure(
        UUID measure,
        UUID rule,
        UUID epoch,
        String node,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant from,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant until,
        String status,
        String reason,
        JsonNode literal,
        List<UUID> evidence,
        UUID supersedes
    ) {}

    record HistoricalWindowComparison(String confirmationDigest, WindowComparison comparison) {}

    record WindowCorrectionRequest(
        HistoricalWindowComparisonRequest window,
        String confirmationDigest,
        boolean updateAlert
    ) {}

    record WindowCorrection(
        UUID correctionId,
        String confirmationDigest,
        WindowComparison comparison,
        UUID alertProposalId
    ) {}
}
