package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.security.OrganizationCapability;
import java.io.IOException;

public final class OrganizationCapabilityJsonDeserializer
    extends StdDeserializer<OrganizationCapability>
{

    public OrganizationCapabilityJsonDeserializer() {
        super(OrganizationCapability.class);
    }

    @Override
    public OrganizationCapability deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                OrganizationCapability.class,
                JsonToken.VALUE_STRING,
                "Organization capability must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return OrganizationCapability.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                OrganizationCapability.class,
                "Unsupported organization capability"
            );
        }
    }
}
