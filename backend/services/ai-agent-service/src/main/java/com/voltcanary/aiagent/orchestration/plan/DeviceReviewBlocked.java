package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.ExistingDevice;
import java.util.List;

/** Server-owned result of checking a proposed device, list or alert rule before its review. */
public final class DeviceReviewBlocked extends RuntimeException {

    static final String DIAGNOSTIC_CATEGORY = "USER_CHOICE";
    static final String VEHICLE_QUESTION_FIELD = "hslVehicleKey";
    static final String LIST_QUESTION_FIELD = "columns";
    static final String CORRECTIONS_QUESTION_FIELD = "edits";
    static final String RULE_THRESHOLD_FIELD = "threshold";
    static final String RULE_METRIC_FIELD = "metric";
    static final String RULE_RECIPIENTS_FIELD = "notificationChannelIds";
    static final String RULE_DEVICE_FIELD = "deviceId";

    public enum Reason {
        EXISTING_DEVICE,
        AMBIGUOUS_DEVICE,
        HSL_IDENTITY_REQUIRED,
        HSL_IDENTITY_CHANGED,
        DEVICE_LIST_REQUIRED,
        DEVICE_LIST_TOO_LONG,
        DEVICE_LIST_NEEDS_CORRECTIONS,
        RULE_THRESHOLD_REQUIRED,
        RULE_METRIC_UNAVAILABLE,
        RULE_UNIT_MISMATCH,
        RULE_RECIPIENTS_REQUIRED,
        RULE_RECIPIENT_DISABLED,
        RULE_RECOVERY_UNAVAILABLE,
    }

    private final Reason reason;
    private final List<ExistingDevice> devices;
    private final String detail;

    public DeviceReviewBlocked(Reason reason, List<ExistingDevice> devices) {
        this(reason, devices, "");
    }

    public DeviceReviewBlocked(Reason reason, List<ExistingDevice> devices, String detail) {
        super(reason.name());
        this.reason = reason;
        this.detail = detail;
        this.devices = List.copyOf(devices);
    }

    public Reason reason() {
        return reason;
    }

    public List<ExistingDevice> devices() {
        return devices;
    }

    String questionField() {
        return switch (reason) {
            case DEVICE_LIST_REQUIRED, DEVICE_LIST_TOO_LONG -> LIST_QUESTION_FIELD;
            case DEVICE_LIST_NEEDS_CORRECTIONS -> CORRECTIONS_QUESTION_FIELD;
            case RULE_THRESHOLD_REQUIRED, RULE_UNIT_MISMATCH -> RULE_THRESHOLD_FIELD;
            case RULE_METRIC_UNAVAILABLE -> RULE_METRIC_FIELD;
            case RULE_RECIPIENTS_REQUIRED, RULE_RECIPIENT_DISABLED -> RULE_RECIPIENTS_FIELD;
            case RULE_RECOVERY_UNAVAILABLE -> RULE_DEVICE_FIELD;
            case
                EXISTING_DEVICE,
                AMBIGUOUS_DEVICE,
                HSL_IDENTITY_REQUIRED,
                HSL_IDENTITY_CHANGED -> VEHICLE_QUESTION_FIELD;
        };
    }

    public String reply() {
        return switch (reason) {
            case EXISTING_DEVICE -> AssistantMessages.EXISTING_DEVICE_OPEN_CARD.text().formatted(
                devices.getFirst().name()
            );
            case AMBIGUOUS_DEVICE -> AssistantMessages.EXISTING_DEVICE_CHOOSE_CARD.text();
            case HSL_IDENTITY_REQUIRED -> AssistantMessages.HSL_IDENTITY_REQUIRED_BEFORE_REVIEW.text();
            case HSL_IDENTITY_CHANGED -> AssistantMessages.HSL_IDENTITY_CHANGED_BEFORE_REVIEW.text();
            case DEVICE_LIST_REQUIRED -> AssistantMessages.DEVICE_GROUP_LIST_REQUIRED.text();
            case DEVICE_LIST_TOO_LONG -> AssistantMessages.DEVICE_GROUP_LIST_TOO_LONG.text().formatted(
                detail
            );
            case DEVICE_LIST_NEEDS_CORRECTIONS -> detail;
            case RULE_THRESHOLD_REQUIRED -> AssistantMessages.RULE_THRESHOLD_REQUIRED.text();
            case RULE_METRIC_UNAVAILABLE -> AssistantMessages.RULE_METRIC_UNAVAILABLE.text().formatted(
                detail
            );
            case RULE_UNIT_MISMATCH -> AssistantMessages.RULE_UNIT_MISMATCH.text().formatted(
                detail
            );
            case RULE_RECIPIENTS_REQUIRED -> AssistantMessages.RULE_RECIPIENTS_REQUIRED.text().formatted(
                detail
            );
            case RULE_RECIPIENT_DISABLED -> AssistantMessages.RULE_RECIPIENT_DISABLED.text().formatted(
                detail
            );
            case RULE_RECOVERY_UNAVAILABLE -> AssistantMessages.RULE_RECOVERY_UNAVAILABLE.text();
        };
    }
}
