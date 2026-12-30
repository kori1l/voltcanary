package com.voltcanary.aiagent.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.aiagent.port.AlertDestinationReads;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;

@RequiredArgsConstructor
public final class AlertDestinationHttpReads implements AlertDestinationReads {

    private final RestClient client;

    @Override
    public JsonNode channels(String authorization) {
        return PlanningContextRead.read(
            client,
            "/alerts/notification-channels",
            authorization,
            false
        );
    }
}
