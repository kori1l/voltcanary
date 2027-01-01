package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.DashboardScopeMode;
import java.io.IOException;

public final class DashboardScopeModeJsonDeserializer extends StdDeserializer<DashboardScopeMode> {

    public DashboardScopeModeJsonDeserializer() {
        super(DashboardScopeMode.class);
    }

    @Override
    public DashboardScopeMode deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                DashboardScopeMode.class,
                JsonToken.VALUE_STRING,
                "Dashboard scope mode must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return DashboardScopeMode.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                DashboardScopeMode.class,
                "Unsupported dashboard scope mode"
            );
        }
    }
}
