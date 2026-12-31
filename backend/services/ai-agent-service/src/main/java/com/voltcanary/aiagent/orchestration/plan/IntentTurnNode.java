package com.voltcanary.aiagent.orchestration.plan;

import java.util.Locale;

/** Nodes of the graph that processes one turn; the ids are stored in the checkpoints. */
enum IntentTurnNode {
    AUTHORIZE,
    PLAN,
    PREPARE,
    STEP,
    ACCEPT,
    COMPILE,
    REPAIR,
    FINISH;

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
