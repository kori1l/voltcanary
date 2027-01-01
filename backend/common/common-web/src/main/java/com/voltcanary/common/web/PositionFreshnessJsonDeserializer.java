package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.position.PositionFreshness;
import java.io.IOException;

public final class PositionFreshnessJsonDeserializer extends StdDeserializer<PositionFreshness> {

    public PositionFreshnessJsonDeserializer() {
        super(PositionFreshness.class);
    }

    @Override
    public PositionFreshness deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                PositionFreshness.class,
                JsonToken.VALUE_STRING,
                "Position freshness must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return PositionFreshness.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                PositionFreshness.class,
                "Unsupported position freshness"
            );
        }
    }
}
