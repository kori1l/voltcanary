package com.voltcanary.aiagent.orchestration.context;

/** Dialogue context budgets, independent of the history loader's page size. */
public final class DialogueProjectionLimits {

    public static final int MAX_MANDATORY_MESSAGES = 12;
    public static final int MAX_VISIBLE_MESSAGES = 12;
    public static final int RECENT_MESSAGE_CANDIDATES = 6;

    private DialogueProjectionLimits() {}
}
