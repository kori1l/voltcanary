package com.voltcanary.aiagent.orchestration.contract;

/** Catalogue projection budgets enforced by the skill registry. */
public final class SkillRegistryLimits {

    public static final int MAX_CATALOGUE_INTENTS = 32;
    public static final int MAX_CATALOGUE_DESCRIPTION_CHARACTERS = 1_000;

    private SkillRegistryLimits() {}
}
