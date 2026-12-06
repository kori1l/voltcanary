package com.voltcanary.aiagent.adapter;

/** Request and projection bounds for scoped domain context loaders. */
public final class ScopedDomainLoaderLimits {

    public static final int MAX_SEARCH_CHARACTERS = 120;
    public static final int MAX_CAPABILITY_DEVICES = 20;
    public static final int MIN_CAPABILITY_DEVICES = 1;
    public static final int MAX_CHOICES = 100;
    public static final int CATALOGUE_OVERFLOW_LOOKAHEAD = 1;
    public static final int MAX_DIAGNOSTICS = 100;
    public static final int MAX_DIAGNOSTIC_CHOICE_IDS = 100;
    public static final int MAX_REFERENCE_CHARACTERS = 160;
    public static final int MAX_KIND_CHARACTERS = 40;
    public static final int MAX_LABEL_CHARACTERS = 255;
    public static final int MAX_DIAGNOSTIC_CODE_CHARACTERS = 160;
    public static final int MAX_DIAGNOSTIC_MESSAGE_CHARACTERS = 2_000;
    public static final int MIN_TEXT_CHARACTERS = 1;

    private ScopedDomainLoaderLimits() {}
}
