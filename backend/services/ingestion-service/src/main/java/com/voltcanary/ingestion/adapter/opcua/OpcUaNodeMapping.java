package com.voltcanary.ingestion.adapter.opcua;

import com.voltcanary.common.business.source.ConnectorProfile.OpcValue;

public record OpcUaNodeMapping(
    String metric,
    String nodeId,
    String namespaceUri,
    String browsePath,
    OpcValue dataType,
    double scale,
    double offset,
    String unit
) {}
