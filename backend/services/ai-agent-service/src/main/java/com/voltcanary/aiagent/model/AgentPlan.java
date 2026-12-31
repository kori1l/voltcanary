package com.voltcanary.aiagent.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AgentPlan(
    UUID id,
    UUID userId,
    String userMessage,
    String summary,
    String explanation,
    List<String> safetyNotes,
    List<AgentAction> actions,
    Instant createdAt,
    String providerType,
    String providerName,
    String modelId,
    UUID providerId,
    UUID modelConfigId,
    boolean fallbackUsed,
    PlanningQuestion clarification
) {
    public AgentPlan(
        UUID id,
        UUID userId,
        String userMessage,
        String summary,
        String explanation,
        List<String> safetyNotes,
        List<AgentAction> actions,
        Instant createdAt,
        String providerType,
        String providerName,
        String modelId,
        UUID providerId,
        UUID modelConfigId,
        boolean fallbackUsed
    ) {
        this(
            id,
            userId,
            userMessage,
            summary,
            explanation,
            safetyNotes,
            actions,
            createdAt,
            providerType,
            providerName,
            modelId,
            providerId,
            modelConfigId,
            fallbackUsed,
            null
        );
    }

    public AgentPlan(
        UUID id,
        UUID userId,
        String userMessage,
        String summary,
        String explanation,
        List<String> safetyNotes,
        List<AgentAction> actions,
        Instant createdAt
    ) {
        this(
            id,
            userId,
            userMessage,
            summary,
            explanation,
            safetyNotes,
            actions,
            createdAt,
            "rules",
            "Rules",
            "rule-based planner",
            null,
            null,
            true
        );
    }

    /** The next text and actions for the same request; an earlier question no longer applies. */
    public AgentPlan revised(String nextSummary, String nextExplanation, List<AgentAction> next) {
        return revised(nextSummary, nextExplanation, next, null);
    }

    public AgentPlan revised(
        String nextSummary,
        String nextExplanation,
        List<AgentAction> next,
        PlanningQuestion question
    ) {
        return new AgentPlan(
            id,
            userId,
            userMessage,
            nextSummary,
            nextExplanation,
            safetyNotes,
            next,
            createdAt,
            providerType,
            providerName,
            modelId,
            providerId,
            modelConfigId,
            fallbackUsed,
            question
        );
    }
}
