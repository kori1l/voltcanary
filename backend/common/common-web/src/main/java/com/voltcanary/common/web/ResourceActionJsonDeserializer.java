package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.security.ResourceAction;
import java.io.IOException;

public final class ResourceActionJsonDeserializer extends StdDeserializer<ResourceAction> {

    public ResourceActionJsonDeserializer() {
        super(ResourceAction.class);
    }

    @Override
    public ResourceAction deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                ResourceAction.class,
                JsonToken.VALUE_STRING,
                "Resource action must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return ResourceAction.fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                ResourceAction.class,
                "Unsupported resource action"
            );
        }
    }
}
