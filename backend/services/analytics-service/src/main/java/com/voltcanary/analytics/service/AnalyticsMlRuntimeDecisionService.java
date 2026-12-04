package com.voltcanary.analytics.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.analytics.domain.MlModelFamily;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalyticsMlRuntimeDecisionService {

    private static final int CANARY_BUCKET_COUNT = 100;

    private final ObjectMapper objectMapper;

    public boolean canaryIncluded(
        UUID accountId,
        UUID deviceId,
        UUID modelVersionId,
        Integer canaryPercent
    ) {
        if (modelVersionId == null) {
            return false;
        }
        int percent =
            canaryPercent == null ? 0 : Math.max(0, Math.min(CANARY_BUCKET_COUNT, canaryPercent));
        if (percent >= CANARY_BUCKET_COUNT) {
            return true;
        }
        if (percent <= 0 || accountId == null || deviceId == null) {
            return false;
        }
        String key = accountId + "|" + deviceId + "|" + modelVersionId;
        return hashBucket(key) < percent;
    }

    public String compatibilityFallbackReason(
        MlModelVersionDto model,
        String deviceType,
        String metric
    ) {
        List<String> compatibleDeviceTypes = model.compatibleDeviceTypes();
        if (
            !compatibleDeviceTypes.isEmpty() &&
            !blankToEmpty(deviceType).isBlank() &&
            compatibleDeviceTypes
                .stream()
                .noneMatch(type -> type.equalsIgnoreCase(blankToEmpty(deviceType)))
        ) {
            return "INCOMPATIBLE_DEVICE_TYPE";
        }
        List<String> supportedMetrics = model.supportedMetrics();
        if (
            model.family() != MlModelFamily.FAILURE_PREDICTION &&
            !supportedMetrics.isEmpty() &&
            !blankToEmpty(metric).isBlank() &&
            supportedMetrics.stream().noneMatch(item -> item.equalsIgnoreCase(blankToEmpty(metric)))
        ) {
            return "INCOMPATIBLE_FEATURE_SCHEMA";
        }
        return "";
    }

    public String runtimeModelType(MlModelVersionDto model) {
        return model.family() == MlModelFamily.FAILURE_PREDICTION
            ? "trained_failure_prediction"
            : "trained_tabular_anomaly";
    }

    private int hashBucket(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                key.getBytes(StandardCharsets.UTF_8)
            );
            int value = java.nio.ByteBuffer.wrap(digest).getInt();
            return Math.floorMod(value, CANARY_BUCKET_COUNT);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
