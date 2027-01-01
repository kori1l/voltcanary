package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.JsonNode;

/** Exact owner-prepared definition with the digest issued for it. The digest algorithm is the owner's. */
public record PreparedDefinition(JsonNode definition, String digest) {
    public PreparedDefinition {
        if (definition == null || !definition.isObject()) {
            throw new IllegalArgumentException("Prepared definition must be an object");
        }
        if (digest == null || digest.isBlank()) {
            throw new IllegalArgumentException("Prepared definition digest is required");
        }
        definition = definition.deepCopy();
    }
}
