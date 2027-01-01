package com.voltcanary.device.configurable.domain;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * JSON with the library defaults for stored native data. Digests and saved documents depend on
 * these settings, so the mapper of the web layer must not be used here: its settings can change.
 */
public final class PlainJson {

    public static final ObjectMapper MAPPER = new ObjectMapper();

    private PlainJson() {}
}
