package com.voltcanary.aiagent.orchestration.context;

/** Stable identifiers of built-in context loaders and their argument schemas. */
public final class ContextLoaderIds {

    public static final String WORKFLOW_CONTEXT = "workflow.context";
    public static final String WORKFLOW_ARGUMENTS_SCHEMA = "workflow.context:args:1";
    public static final String CONVERSATION_HISTORY = "conversation.history";
    public static final String CONVERSATION_ARGUMENTS_SCHEMA = "conversation.history:args:1";

    private ContextLoaderIds() {}
}
