package com.voltcanary.ingestion.adapter.mqtt;

import java.util.UUID;

public record MqttAdapterRequest(String topic, byte[] payload, UUID accountId) {
    public MqttAdapterRequest(String topic, byte[] payload) {
        this(topic, payload, null);
    }
}
