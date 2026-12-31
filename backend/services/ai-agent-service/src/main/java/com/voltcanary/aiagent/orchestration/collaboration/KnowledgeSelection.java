package com.voltcanary.aiagent.orchestration.collaboration;

import com.fasterxml.jackson.databind.JsonNode;

/** Fields of the turn selection that set the knowledge collections of a plan. */
public enum KnowledgeSelection {
    CORPUS_REF("knowledgeCorpusRef"),
    CORPUS_SCOPE("knowledgeCorpusScope");

    /** Values of {@link #CORPUS_SCOPE}. */
    public enum Scope {
        CLEAR;

        public boolean isScope(String value) {
            return name().equals(value);
        }
    }

    private final String wireValue;

    KnowledgeSelection(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    /** @param item an entry of the turn selection */
    public boolean isFieldOf(JsonNode item) {
        return wireValue.equals(item.path("field").asText());
    }
}
