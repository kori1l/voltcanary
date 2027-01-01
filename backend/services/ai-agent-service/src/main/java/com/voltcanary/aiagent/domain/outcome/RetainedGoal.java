package com.voltcanary.aiagent.domain.outcome;

import com.voltcanary.aiagent.domain.GoalDisposition;

/** One recorded goal as the verifier sees it: who asked for it and whether it still needs evidence. */
public record RetainedGoal(
    String goalId,
    String sourceMessageId,
    GoalDisposition disposition,
    String supersededByMessageId
) {}
