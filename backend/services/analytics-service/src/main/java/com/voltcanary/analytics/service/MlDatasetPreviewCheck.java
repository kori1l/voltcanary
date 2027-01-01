package com.voltcanary.analytics.service;

import com.voltcanary.analytics.domain.AnalyticsFailure;
import com.voltcanary.analytics.dto.MlDatasetLabelReadinessDto;
import com.voltcanary.analytics.dto.MlInternalDatasetRequest;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Compares a create request with the preview the user has seen. */
@Component
@RequiredArgsConstructor
public class MlDatasetPreviewCheck {

    private static final String PREVIEW_STALE = "PREVIEW_STALE";

    private final MlDatasetLabelReadinessService labelReadinessService;
    private final MlDatasetPreviewService previewService;
    private final MlDatasetSupportService support;

    void requireFresh(
        UUID accountId,
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation
    ) {
        if (support.isBlank(request.previewHash()) && support.isBlank(request.previewId())) {
            return;
        }
        if (support.isBlank(request.previewHash())) {
            throw new ApplicationFailure(
                AnalyticsFailure.PREVIEW_HASH_REQUIRED,
                "previewHash is required when previewId is supplied"
            );
        }
        MlDatasetLabelReadinessDto labelReadiness = labelReadinessService.labelReadiness(
            accountId,
            support.normalizedModelFamily(request.modelFamily()),
            request.horizonDays(),
            request.from(),
            request.to(),
            validation
        );
        String currentHash = previewService.previewHash(
            accountId,
            request,
            validation,
            labelReadiness
        );
        if (!request.previewHash().equals(currentHash)) {
            Map<String, Object> dependency = new LinkedHashMap<>();
            dependency.put("type", "preview");
            dependency.put(
                "id",
                support.isBlank(request.previewId())
                    ? support.previewId(request.previewHash())
                    : request.previewId()
            );
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("code", PREVIEW_STALE);
            details.put("submittedPreviewHash", request.previewHash());
            details.put("currentPreviewHash", currentHash);
            details.put("validationMessages", validation.messages());
            dependency.put("details", details);
            throw new MlLifecycleConflictException(
                PREVIEW_STALE,
                "Dataset preview is stale; request a fresh preview before creating.",
                dependency
            );
        }
    }

    Map<String, Object> qualityProfile(
        UUID accountId,
        MlInternalDatasetRequest request,
        MlDatasetValidationResult validation
    ) {
        Map<String, Object> qualityProfile = new LinkedHashMap<>(validation.qualityProfile());
        MlDatasetLabelReadinessDto labelReadiness = labelReadinessService.labelReadiness(
            accountId,
            support.normalizedModelFamily(request.modelFamily()),
            request.horizonDays(),
            request.from(),
            request.to(),
            validation
        );
        if (labelReadiness != null) {
            qualityProfile.put("labelCoverage", support.labelReadinessMap(labelReadiness));
        }
        if (!support.isBlank(request.previewHash()) || !support.isBlank(request.previewId())) {
            Map<String, Object> preview = new LinkedHashMap<>();
            preview.put(
                "previewId",
                support.isBlank(request.previewId())
                    ? support.previewId(request.previewHash())
                    : request.previewId()
            );
            preview.put("previewHash", request.previewHash());
            preview.put(
                "currentPreviewHash",
                previewService.previewHash(accountId, request, validation, labelReadiness)
            );
            preview.put("modelFamily", support.normalizedModelFamily(request.modelFamily()).name());
            preview.put("horizonDays", request.horizonDays());
            preview.put(
                "metricSelectionMode",
                support.normalizedMetricSelectionMode(request.metricSelectionMode()).name()
            );
            preview.put("expiresMatchedAtCreate", true);
            if (labelReadiness != null) {
                preview.put("labelReadiness", support.labelReadinessMap(labelReadiness));
            }
            qualityProfile.put("selectedPreview", preview);
        }
        return qualityProfile;
    }
}
