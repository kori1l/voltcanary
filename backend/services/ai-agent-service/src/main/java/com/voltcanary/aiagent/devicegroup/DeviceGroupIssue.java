package com.voltcanary.aiagent.devicegroup;

import com.voltcanary.aiagent.i18n.AssistantMessages;

/** Why a row cannot be created as written. Each issue keeps the row out of the reviewed group. */
enum DeviceGroupIssue {
    TOO_MANY_VALUES(AssistantMessages.DEVICE_GROUP_TOO_MANY_VALUES),
    MISSING_NAME(AssistantMessages.DEVICE_GROUP_MISSING_NAME),
    VALUE_TOO_LONG(AssistantMessages.DEVICE_GROUP_VALUE_TOO_LONG),
    MISSING_TYPE(AssistantMessages.DEVICE_GROUP_MISSING_TYPE),
    UNKNOWN_TYPE(AssistantMessages.DEVICE_GROUP_UNKNOWN_TYPE),
    MISSING_PROTOCOL(AssistantMessages.DEVICE_GROUP_MISSING_PROTOCOL),
    UNSUPPORTED_PROTOCOL(AssistantMessages.DEVICE_GROUP_UNSUPPORTED_PROTOCOL),
    MISSING_EXTERNAL_ID(AssistantMessages.DEVICE_GROUP_MISSING_EXTERNAL_ID),
    INVALID_EXTERNAL_ID(AssistantMessages.DEVICE_GROUP_INVALID_EXTERNAL_ID),
    MISSING_ENDPOINT(AssistantMessages.DEVICE_GROUP_MISSING_ENDPOINT),
    INVALID_ENDPOINT(AssistantMessages.DEVICE_GROUP_INVALID_ENDPOINT),
    ENDPOINT_CONTAINS_SECRET(AssistantMessages.DEVICE_GROUP_ENDPOINT_CONTAINS_SECRET),
    ENDPOINT_NOT_USED(AssistantMessages.DEVICE_GROUP_ENDPOINT_NOT_USED),
    DUPLICATE_ROW(AssistantMessages.DEVICE_GROUP_DUPLICATE_ROW),
    EXISTING_DEVICE(AssistantMessages.DEVICE_GROUP_EXISTING_DEVICE);

    private final AssistantMessages message;

    DeviceGroupIssue(AssistantMessages message) {
        this.message = message;
    }

    String text() {
        return message.text();
    }
}
