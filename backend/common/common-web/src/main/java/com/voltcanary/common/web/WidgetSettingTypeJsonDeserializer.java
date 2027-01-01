package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.WidgetSettingType;
import java.io.IOException;

public final class WidgetSettingTypeJsonDeserializer extends StdDeserializer<WidgetSettingType> {

    public WidgetSettingTypeJsonDeserializer() {
        super(WidgetSettingType.class);
    }

    @Override
    public WidgetSettingType deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                WidgetSettingType.class,
                JsonToken.VALUE_STRING,
                "Widget setting type must be a textual name"
            );
        }
        try {
            return WidgetSettingType.fromWire(parser.getText());
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                parser.getText(),
                WidgetSettingType.class,
                "Unsupported widget setting type"
            );
        }
    }
}
