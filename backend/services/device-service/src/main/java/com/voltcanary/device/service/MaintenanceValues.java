package com.voltcanary.device.service;

import com.voltcanary.common.events.device.MaintenanceStatus;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.domain.MaintenanceOperation;
import com.voltcanary.device.domain.MaintenancePolicy;
import com.voltcanary.device.domain.MaintenanceWindow;
import com.voltcanary.device.i18n.DeviceMessages;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

final class MaintenanceValues {

    private MaintenanceValues() {}

    static MaintenanceStatus status(MaintenanceOperation operation, Instant now) {
        return MaintenanceStatus.at(
            operation.getStartAt(),
            operation.getEndAt(),
            operation.getCancelledAt(),
            now
        );
    }

    static MaintenanceStatus status(MaintenanceWindow window, Instant now) {
        return MaintenanceStatus.at(
            window.getStartAt(),
            window.getEndAt(),
            window.getCancelledAt(),
            now
        );
    }

    static boolean isFinished(MaintenanceOperation operation, Instant now) {
        return operation.getCancelledAt() == null && !now.isBefore(operation.getEndAt());
    }

    static boolean isFinished(MaintenanceWindow window, Instant now) {
        return window.getCancelledAt() == null && !now.isBefore(window.getEndAt());
    }

    static void validateRange(Instant startAt, Instant endAt) {
        if (startAt == null || endAt == null) {
            throw new InvalidRequestException(DeviceMessages.START_AND_END_REQUIRED);
        }
        if (!endAt.isAfter(startAt)) {
            throw new InvalidRequestException(DeviceMessages.END_NOT_AFTER_START);
        }
    }

    static void validateQueryRange(Instant from, Instant to) {
        if (from != null && to != null && !to.isAfter(from)) {
            throw new InvalidRequestException(DeviceMessages.TO_NOT_AFTER_FROM);
        }
    }

    static String normalizeRequired(String value, int maxLength, String field) {
        String normalized = normalizeOptional(value, maxLength, field);
        if (normalized == null) {
            throw new InvalidRequestException(DeviceMessages.FIELD_REQUIRED, field);
        }
        return normalized;
    }

    static String normalizeOptional(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw new InvalidRequestException(DeviceMessages.FIELD_TOO_LONG, field, maxLength);
        }
        return normalized;
    }

    static int normalizedLimit(Integer limit) {
        if (limit == null) {
            return MaintenancePolicy.DEFAULT_LIST_ROWS;
        }
        if (limit < MaintenancePolicy.MIN_LIST_ROWS || limit > MaintenancePolicy.MAX_LIST_ROWS) {
            throw new InvalidRequestException(
                DeviceMessages.LIMIT_OUT_OF_RANGE,
                MaintenancePolicy.MAX_LIST_ROWS
            );
        }
        return limit;
    }

    static int normalizedOffset(Integer offset) {
        if (offset == null) {
            return MaintenancePolicy.FIRST_OFFSET;
        }
        if (offset < MaintenancePolicy.FIRST_OFFSET) {
            throw new InvalidRequestException(DeviceMessages.OFFSET_NEGATIVE);
        }
        return offset;
    }

    static boolean defaultTrue(Boolean value) {
        return value == null || value;
    }

    static List<UUID> normalizeDeviceIds(List<UUID> deviceIds) {
        if (deviceIds == null) {
            return List.of();
        }
        return new ArrayList<>(new LinkedHashSet<>(deviceIds));
    }
}
