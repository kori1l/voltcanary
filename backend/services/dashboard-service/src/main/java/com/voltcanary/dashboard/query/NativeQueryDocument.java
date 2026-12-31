package com.voltcanary.dashboard.query;

import com.fasterxml.jackson.databind.JsonNode;

/** The parts of a VCL document that a dashboard checks; the device service owns the language. */
final class NativeQueryDocument {

    private static final String LANGUAGE = "VCL/1";
    private static final String QUERY_KIND = "QUERY";
    private static final String LIVE_MODE = "LIVE";

    private NativeQueryDocument() {}

    static boolean isQuery(JsonNode document) {
        return (
            LANGUAGE.equals(document.path("language").asText()) &&
            QUERY_KIND.equals(document.path("kind").asText())
        );
    }

    static boolean readsLiveData(JsonNode spec) {
        return LIVE_MODE.equals(spec.at("/read/mode").asText());
    }
}
