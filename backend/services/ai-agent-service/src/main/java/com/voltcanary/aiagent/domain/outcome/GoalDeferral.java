package com.voltcanary.aiagent.domain.outcome;

/** A pending goal the user explicitly left for a separate turn. The writer cannot create one. */
public record GoalDeferral(String goalId, String approvedByMessageId) {}
