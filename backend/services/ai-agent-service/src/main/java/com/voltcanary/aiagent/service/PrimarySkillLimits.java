package com.voltcanary.aiagent.service;

/** Input and context budgets for the primary tool manifests. */
public final class PrimarySkillLimits {

    public static final int MAX_GENERAL_NAME_CHARACTERS = 255;
    public static final int MAX_DEVICE_DETAILS_CHARACTERS = 255;
    public static final long MAX_STRING_PARAMETER_CHARACTERS = 8_000L;
    public static final int MAX_WORKFLOW_CONTEXT_DEVICES = 20;
    public static final long MAX_CONTEXT_BYTES = 200_000L;

    private PrimarySkillLimits() {}
}
