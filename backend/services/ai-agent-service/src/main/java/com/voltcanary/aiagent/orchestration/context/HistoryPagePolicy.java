package com.voltcanary.aiagent.orchestration.context;

/** The history loader's public page bound and pagination lookahead. */
public final class HistoryPagePolicy {

    public static final int MIN_MESSAGES = 1;
    public static final int MAX_MESSAGES = 12;
    public static final int DEFAULT_MESSAGES = MAX_MESSAGES;
    public static final int LOOKAHEAD_MESSAGES = 1;
    public static final int MAX_DATABASE_ROWS = MAX_MESSAGES + LOOKAHEAD_MESSAGES;
    public static final long INITIAL_AFTER_SEQUENCE = 0L;

    private HistoryPagePolicy() {}
}
