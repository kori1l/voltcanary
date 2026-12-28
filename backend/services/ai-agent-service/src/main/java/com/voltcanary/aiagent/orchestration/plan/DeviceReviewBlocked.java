package com.voltcanary.aiagent.orchestration.plan;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import com.voltcanary.aiagent.orchestration.contract.AssistantProtocol.ExistingDevice;
import java.util.List;

/** Server-owned result of checking a proposed device before issuing a review. */
public final class DeviceReviewBlocked extends RuntimeException {
    static final String DIAGNOSTIC_CATEGORY = "USER_CHOICE";
    static final String VEHICLE_QUESTION_FIELD = "hslVehicleKey";

    public enum Reason {
        EXISTING_DEVICE,
        AMBIGUOUS_DEVICE,
        HSL_IDENTITY_REQUIRED,
        HSL_IDENTITY_CHANGED
    }

    private final Reason reason;
    private final List<ExistingDevice> devices;

    public DeviceReviewBlocked(Reason reason, List<ExistingDevice> devices) {
        super(reason.name());
        this.reason = reason;
        this.devices = List.copyOf(devices);
    }

    public Reason reason() {
        return reason;
    }

    public List<ExistingDevice> devices() {
        return devices;
    }

    public String reply() {
        return switch (reason) {
            case EXISTING_DEVICE -> AssistantMessages.EXISTING_DEVICE_OPEN_CARD.text()
                .formatted(devices.getFirst().name());
            case AMBIGUOUS_DEVICE -> AssistantMessages.EXISTING_DEVICE_CHOOSE_CARD.text();
            case HSL_IDENTITY_REQUIRED -> AssistantMessages.HSL_IDENTITY_REQUIRED_BEFORE_REVIEW.text();
            case HSL_IDENTITY_CHANGED -> AssistantMessages.HSL_IDENTITY_CHANGED_BEFORE_REVIEW.text();
        };
    }
}
