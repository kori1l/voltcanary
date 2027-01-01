package com.voltcanary.aiagent.domain;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.business.failure.FailureCode;
import com.voltcanary.common.business.failure.FailureKind;

/** Every expected failure of this service, apart from the rejections of an assistant plan. */
public enum AiAgentFailure implements FailureCode {
    ACCOUNT_SCOPE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    ACCOUNT_SETUP_REQUIRED(FailureKind.CONFLICT),
    ACTIVE_ACCOUNT_REQUIRED(FailureKind.FORBIDDEN),
    ASSISTANT_INPUT_REJECTED(FailureKind.INVALID_REQUEST),
    CATALOGUE_TOO_LARGE(FailureKind.UNPROCESSABLE),
    CATALOGUE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    CLARIFICATION_INVALID(FailureKind.INVALID_REQUEST),
    CLARIFICATION_LIMIT_REACHED(FailureKind.UNPROCESSABLE),
    CLARIFICATION_REQUIRED(FailureKind.CONFLICT),
    CONFIRMATION_REQUIRED(FailureKind.CONFLICT),
    CONTEXT_UNAVAILABLE(FailureKind.UNAVAILABLE),
    CONVERSATION_CONFLICT(FailureKind.CONFLICT),
    CONVERSATION_NOT_FOUND(FailureKind.NOT_FOUND),
    DASHBOARD_CAPABILITIES_INVALID(FailureKind.UNAVAILABLE),
    DASHBOARD_CAPABILITIES_UNAVAILABLE(FailureKind.UNAVAILABLE),
    DASHBOARD_DATA_NOT_FOUND(FailureKind.NOT_FOUND),
    DASHBOARD_DATA_SELECTION_TOO_LARGE(FailureKind.UNPROCESSABLE),
    DASHBOARD_SELECTION_INVALID(FailureKind.UNPROCESSABLE),
    DASHBOARD_TASK_CONFLICT(FailureKind.CONFLICT),
    DASHBOARD_TASK_EXPIRED(FailureKind.EXPIRED),
    DASHBOARD_TASK_NOT_FOUND(FailureKind.NOT_FOUND),
    DASHBOARD_TASK_REVISION_INVALID(FailureKind.INVALID_REQUEST),
    DASHBOARD_TASK_TOO_LONG(FailureKind.UNPROCESSABLE),
    DEVICE_CATALOGUE_UNAVAILABLE(FailureKind.UNAVAILABLE),
    DEVICE_SELECTION_INVALID(FailureKind.INVALID_REQUEST),
    DEVICE_SELECTION_LOST(FailureKind.CONFLICT),
    DEVICE_SELECTION_TOO_LARGE(FailureKind.UNPROCESSABLE),
    DISABLED_MODEL_AS_DEFAULT(FailureKind.INVALID_REQUEST),
    MESSAGE_NOT_FOUND(FailureKind.NOT_FOUND),
    MESSAGE_PAYLOAD_INVALID(FailureKind.INVALID_REQUEST),
    MODEL_CONFIG_NOT_FOUND(FailureKind.NOT_FOUND),
    MODEL_OUTPUT_LIMIT(FailureKind.BAD_DEPENDENCY_RESPONSE),
    MODEL_PROVIDER_NOT_FOUND(FailureKind.NOT_FOUND),
    NATIVE_REVIEW_CHANGED(FailureKind.CONFLICT),
    ORGANIZATION_ACCESS_DENIED(FailureKind.FORBIDDEN),
    OWNING_REVIEW_EXPIRED(FailureKind.CONFLICT),
    PAGE_INVALID(FailureKind.INVALID_REQUEST),
    PARENT_PLAN_CHANGED(FailureKind.CONFLICT),
    PENDING_CHANGES_TOO_LARGE(FailureKind.UNPROCESSABLE),
    PLAN_ALREADY_STARTED(FailureKind.CONFLICT),
    PLAN_EXPIRED(FailureKind.EXPIRED),
    PLAN_NOT_CLARIFIABLE(FailureKind.CONFLICT),
    PLAN_NOT_FOUND(FailureKind.NOT_FOUND),
    PLAN_TOO_LARGE(FailureKind.UNPROCESSABLE),
    PLAN_VERSION_CHANGED(FailureKind.CONFLICT),
    PROVIDER_API_KEY_REQUIRED(FailureKind.INVALID_REQUEST),
    PROVIDER_FAILED(FailureKind.BAD_DEPENDENCY_RESPONSE),
    PROVIDER_HAS_NO_MODELS(FailureKind.INVALID_REQUEST),
    PROVIDER_TYPE_UNSUPPORTED(FailureKind.INVALID_REQUEST),
    RECORDED_RESOURCE_INVALID(FailureKind.CONFLICT),
    RESOURCE_LABEL_TOO_LONG(FailureKind.UNPROCESSABLE),
    RESOURCE_SELECTION_INVALID(FailureKind.INVALID_REQUEST),
    RESOURCE_UNAVAILABLE(FailureKind.NOT_FOUND),
    RESTORED_NAME_CONFLICT(FailureKind.UNPROCESSABLE),
    REVIEW_VERSION_UNAVAILABLE(FailureKind.UNPROCESSABLE),
    SELECTED_MODEL_UNAVAILABLE(FailureKind.NOT_FOUND),
    SELECTED_PROVIDER_UNAVAILABLE(FailureKind.NOT_FOUND),
    SOURCE_NOT_FOUND(FailureKind.NOT_FOUND),
    SOURCE_SELECTION_INVALID(FailureKind.UNPROCESSABLE),
    TRACE_CAPTURE_LIMIT(FailureKind.UNAVAILABLE),
    WIDGET_DESCRIPTOR_CHANGED(FailureKind.CONFLICT);

    private final FailureKind kind;

    AiAgentFailure(FailureKind kind) {
        this.kind = kind;
    }

    @Override
    public FailureKind kind() {
        return kind;
    }

    /** @param diagnostic text for logs and the error answer, without private data */
    public ApplicationFailure because(String diagnostic) {
        return new ApplicationFailure(this, diagnostic);
    }

    public ApplicationFailure because(String diagnostic, Throwable cause) {
        return new ApplicationFailure(this, diagnostic, cause);
    }
}
