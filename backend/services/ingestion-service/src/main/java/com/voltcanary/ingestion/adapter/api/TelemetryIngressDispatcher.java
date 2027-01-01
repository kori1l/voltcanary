package com.voltcanary.ingestion.adapter.api;

import com.voltcanary.ingestion.canonical.AdapterType;
import com.voltcanary.ingestion.canonical.IncomingTelemetryMessage;
import com.voltcanary.ingestion.canonical.ProtocolType;
import com.voltcanary.ingestion.canonical.TransportType;

public interface TelemetryIngressDispatcher {
    <T> IncomingTelemetryMessage dispatch(
        AdapterType adapterType,
        ProtocolType protocol,
        TransportType transport,
        Class<T> requestType,
        T request,
        SourceRuntimeConfig sourceRuntimeConfig
    );
}
