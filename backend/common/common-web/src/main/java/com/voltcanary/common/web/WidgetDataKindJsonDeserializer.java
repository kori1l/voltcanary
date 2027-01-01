package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.WidgetDataKind;
import java.io.IOException;

public final class WidgetDataKindJsonDeserializer extends StdDeserializer<WidgetDataKind> {

    public WidgetDataKindJsonDeserializer() {
        super(WidgetDataKind.class);
    }

    @Override
    public WidgetDataKind deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                WidgetDataKind.class,
                JsonToken.VALUE_STRING,
                "Widget data kind must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return WidgetDataKind.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                WidgetDataKind.class,
                "Unsupported widget data kind"
            );
        }
    }
}
