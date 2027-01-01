package com.voltcanary.identity.security;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.security.UserRole;
import java.io.IOException;

public final class UserRoleJsonDeserializer extends StdDeserializer<UserRole> {

    public UserRoleJsonDeserializer() {
        super(UserRole.class);
    }

    @Override
    public UserRole deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                UserRole.class,
                JsonToken.VALUE_STRING,
                "User role must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return UserRole.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(value, UserRole.class, "Unsupported user role");
        }
    }
}
