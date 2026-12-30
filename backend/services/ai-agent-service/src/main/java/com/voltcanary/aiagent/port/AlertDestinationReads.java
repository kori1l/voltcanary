package com.voltcanary.aiagent.port;

import com.fasterxml.jackson.databind.JsonNode;

/** Caller-scoped notification channels that a reviewed rule may name as recipients. */
public interface AlertDestinationReads {
    JsonNode channels(String authorization);
}
