package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.business.dashboard.DashboardFreshnessPolicy;
import java.io.IOException;

public final class DashboardFreshnessPolicyJsonDeserializer
    extends StdDeserializer<DashboardFreshnessPolicy>
{

    public DashboardFreshnessPolicyJsonDeserializer() {
        super(DashboardFreshnessPolicy.class);
    }

    @Override
    public DashboardFreshnessPolicy deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                DashboardFreshnessPolicy.class,
                JsonToken.VALUE_STRING,
                "Freshness policy must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return DashboardFreshnessPolicy.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                DashboardFreshnessPolicy.class,
                "Unsupported freshness policy"
            );
        }
    }
}
