package com.voltcanary.common.web;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import com.voltcanary.common.business.dashboard.DashboardCadenceSource;
import java.io.IOException;

public final class DashboardCadenceSourceJsonSerializer
    extends StdSerializer<DashboardCadenceSource>
{

    public DashboardCadenceSourceJsonSerializer() {
        super(DashboardCadenceSource.class);
    }

    @Override
    public void serialize(
        DashboardCadenceSource value,
        JsonGenerator generator,
        SerializerProvider provider
    ) throws IOException {
        generator.writeString(value.wireValue());
    }
}
