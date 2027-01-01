package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import java.io.IOException;

public final class DashboardCadenceSourceJsonDeserializer
    extends StdDeserializer<DashboardCadenceSource>
{

    public DashboardCadenceSourceJsonDeserializer() {
        super(DashboardCadenceSource.class);
    }

    @Override
    public DashboardCadenceSource deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                DashboardCadenceSource.class,
                JsonToken.VALUE_STRING,
                "Cadence source must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return DashboardCadenceSource.fromWire(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                DashboardCadenceSource.class,
                "Unsupported cadence source"
            );
        }
    }
}
