package com.voltcanary.analytics.vcl.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.analytics.vcl.RuleCutovers;
import com.voltcanary.analytics.vcl.RuleDeployment;
import com.voltcanary.analytics.vcl.RuleStartCheckpoint;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Facade for reviewed rule compilation, inspection, correction and lifecycle operations. */
@Service
@RequiredArgsConstructor
public final class ReviewedRuleCutovers implements RuleCutovers {

    private final ReviewedRuleCompilation compilationReads;
    private final ReviewedWindowComparisons windowComparisons;
    private final ReviewedHistoricalMeasures historicalMeasures;
    private final ReviewedWindowCorrections windowCorrections;
    private final ReviewedRuleLifecycle lifecycle;

    @Override
    public JsonNode circleDependencies(String authorization, UUID actor, UUID id, long revision) {
        return compilationReads.circleDependencies(authorization, actor, id, revision);
    }

    @Override
    public RuleStartCheckpoint preview(String authorization, UUID actor, Preview preview) {
        return compilationReads.preview(authorization, actor, preview);
    }

    @Override
    public SessionPreview previewSession(
        String authorization,
        UUID actor,
        SessionPreviewRequest request
    ) {
        return compilationReads.previewSession(authorization, actor, request);
    }

    @Override
    public CompilationReceipt compile(String authorization, UUID actor, byte[] body) {
        return compilationReads.compile(authorization, actor, body);
    }

    @Override
    public WindowPreview previewWindow(
        String authorization,
        UUID actor,
        WindowPreviewRequest request
    ) {
        return windowComparisons.previewWindow(authorization, actor, request);
    }

    @Override
    public WindowComparison compareWindows(
        String authorization,
        UUID actor,
        WindowComparisonRequest request
    ) {
        return windowComparisons.compareWindows(authorization, actor, request);
    }

    @Override
    public HistoricalMeasure readHistoricalMeasure(
        String authorization,
        UUID actor,
        HistoricalMeasureRequest request
    ) {
        return historicalMeasures.readHistoricalMeasure(authorization, actor, request);
    }

    @Override
    public HistoricalMeasurePage listHistoricalMeasures(
        String authorization,
        UUID actor,
        HistoricalMeasurePageRequest request
    ) {
        return historicalMeasures.listHistoricalMeasures(authorization, actor, request);
    }

    @Override
    public DeployedRuleCheckpoint deployedRuleCheckpoint(
        String authorization,
        UUID actor,
        DeployedRuleRequest request
    ) {
        return historicalMeasures.deployedRuleCheckpoint(authorization, actor, request);
    }

    @Override
    public HistoricalWindowComparison compareHistoricalWindow(
        String authorization,
        UUID actor,
        HistoricalWindowComparisonRequest request
    ) {
        return windowCorrections.compareHistoricalWindow(authorization, actor, request);
    }

    @Override
    public WindowCorrection publishHistoricalWindow(
        String authorization,
        UUID actor,
        WindowCorrectionRequest request
    ) {
        return windowCorrections.publishHistoricalWindow(authorization, actor, request);
    }

    @Override
    public RuleDeployment apply(
        String authorization,
        UUID actor,
        UUID reviewId,
        RuleStartCheckpoint checkpoint
    ) {
        return lifecycle.apply(authorization, actor, reviewId, checkpoint);
    }

    @Override
    public RuleDeployment pause(String authorization, UUID actor, UUID reviewId) {
        return lifecycle.pause(authorization, actor, reviewId);
    }
}
