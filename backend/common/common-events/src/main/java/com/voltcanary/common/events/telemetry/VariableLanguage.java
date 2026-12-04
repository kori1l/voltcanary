package com.voltcanary.common.events.telemetry;

/** Bounds of the published variable expression language, shared by validation and evaluation. */
public final class VariableLanguage {

    public static final String VERSION = "v1";
    public static final int MAX_INPUTS = 8;
    public static final int MAX_EXPRESSION_NODES = 64;
    public static final int MAX_EXPRESSION_DEPTH = 12;
    public static final int ROOT_EXPRESSION_DEPTH = 0;
    public static final int OBSERVED_INPUT_COUNT = 1;
    public static final int MAX_KEY_CHARACTERS = 64;
    public static final int MAX_ALIAS_CHARACTERS = 32;
    public static final int MAX_LABEL_CHARACTERS = 80;

    private VariableLanguage() {}
}
