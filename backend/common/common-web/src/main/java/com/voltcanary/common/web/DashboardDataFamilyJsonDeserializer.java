package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import java.io.IOException;

public final class DashboardDataFamilyJsonDeserializer
    extends StdDeserializer<DashboardDataFamily>
{

    public DashboardDataFamilyJsonDeserializer() {
        super(DashboardDataFamily.class);
    }

    @Override
    public DashboardDataFamily deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                DashboardDataFamily.class,
                JsonToken.VALUE_STRING,
                "Dashboard data family must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return DashboardDataFamily.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                DashboardDataFamily.class,
                "Unsupported dashboard data family"
            );
        }
    }
}
