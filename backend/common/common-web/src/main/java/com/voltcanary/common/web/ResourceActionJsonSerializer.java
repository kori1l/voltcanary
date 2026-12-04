package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.voltcanary.common.security.ResourceAction;
import java.io.IOException;

public final class ResourceActionJsonSerializer extends StdSerializer<ResourceAction> {

    public ResourceActionJsonSerializer() {
        super(ResourceAction.class);
    }

    @Override
    public void serialize(
        ResourceAction value,
        JsonGenerator generator,
        SerializerProvider provider
    ) throws IOException {
        generator.writeString(value.wireValue());
    }
}
