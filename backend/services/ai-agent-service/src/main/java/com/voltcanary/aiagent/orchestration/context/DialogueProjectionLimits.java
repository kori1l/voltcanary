package com.voltcanary.aiagent.orchestration.context;

/** Dialogue context budgets, independent of the history loader's page size. */
public final class DialogueProjectionLimits {

    public static final int MAX_MANDATORY_MESSAGES = 12;
    public static final int MAX_VISIBLE_MESSAGES = 12;
    /** The latest exchange is always kept, whoever wrote it. */
    public static final int LATEST_MESSAGES = 6;
    /** Earlier messages compete for the remaining places; the user's own words go first. */
    public static final int MESSAGE_CANDIDATES = 24;

    private DialogueProjectionLimits() {}
}
