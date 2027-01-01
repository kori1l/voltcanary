package com.voltcanary.analytics.json;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Jackson defaults without the settings of the application. Stored documents and their digests must
 * not change when the application changes how it writes HTTP bodies.
 */
public final class PlainJson {

    public static final ObjectMapper MAPPER = new ObjectMapper();

    private PlainJson() {}
}
