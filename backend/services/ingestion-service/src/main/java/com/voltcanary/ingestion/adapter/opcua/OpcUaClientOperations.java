package com.voltcanary.ingestion.adapter.opcua;

import com.voltcanary.ingestion.adapter.api.SourceRuntimeConfig;

public interface OpcUaClientOperations {
    default OpcUaAdapterConfig configuration(SourceRuntimeConfig source) {
        return OpcUaAdapterConfig.from(source);
    }

    OpcUaSubscriptionHandle subscribe(OpcUaAdapterConfig config, OpcUaValueChangeHandler handler);
}
