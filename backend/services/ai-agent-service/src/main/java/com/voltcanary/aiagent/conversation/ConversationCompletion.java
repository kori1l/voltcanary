package com.voltcanary.aiagent.conversation;

/** Outcomes accepted by the legacy planning completion transition. */
public enum ConversationCompletion {
    COMPLETED(ConversationRequestStatus.COMPLETED),
    FAILED(ConversationRequestStatus.FAILED);

    private final ConversationRequestStatus requestStatus;

    ConversationCompletion(ConversationRequestStatus requestStatus) {
        this.requestStatus = requestStatus;
    }

    public ConversationRequestStatus requestStatus() {
        return requestStatus;
    }
}
