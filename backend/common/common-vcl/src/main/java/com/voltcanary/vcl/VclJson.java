package com.voltcanary.vcl;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * JSON of the language contracts. Digests depend on these bytes, so the settings of an application
 * mapper must not apply here. {@link VclParser} has its own mapper with strict input limits.
 */
final class VclJson {

    static final ObjectMapper PLAIN = new ObjectMapper();

    private VclJson() {}
}
