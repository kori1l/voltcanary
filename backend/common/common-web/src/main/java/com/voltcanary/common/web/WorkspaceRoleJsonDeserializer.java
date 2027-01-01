package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.voltcanary.common.security.WorkspaceRole;
import java.io.IOException;

public final class WorkspaceRoleJsonDeserializer extends StdDeserializer<WorkspaceRole> {

    public WorkspaceRoleJsonDeserializer() {
        super(WorkspaceRole.class);
    }

    @Override
    public WorkspaceRole deserialize(
        JsonParser parser,
        DeserializationContext context
    ) throws IOException {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            throw context.wrongTokenException(
                parser,
                WorkspaceRole.class,
                JsonToken.VALUE_STRING,
                "Workspace role must be a textual name"
            );
        }
        String value = parser.getText();
        try {
            return WorkspaceRole.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw context.weirdStringException(
                value,
                WorkspaceRole.class,
                "Unsupported workspace role"
            );
        }
    }
}
