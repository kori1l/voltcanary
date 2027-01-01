package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;

/** States of a recorded prediction whose confidence is a real number of its owner. */
public enum StoredPredictionStatus {
    TRAINED_MODEL,
    BASELINE_HEURISTIC,
    READY_ML,
    READY_HEURISTIC;

    public static boolean hasConfidence(JsonNode status) {
        return Arrays.stream(values()).anyMatch(value -> value.name().equals(status.asText()));
    }
}
