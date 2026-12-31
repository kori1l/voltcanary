package com.voltcanary.aiagent.settings;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.ai.traces")
@Getter
public class TraceProperties {

    private static final int DEFAULT_MAX_EVENTS = 256;
    private static final int MIN_EVENT_LIMIT = 16;
    private static final int MAX_EVENT_LIMIT = 1024;
    private static final int DEFAULT_MAX_PAYLOAD_BYTES = 8192;
    private static final int MIN_PAYLOAD_LIMIT_BYTES = 512;
    private static final int MAX_PAYLOAD_LIMIT_BYTES = 65536;
    private static final int DEFAULT_MAX_TURN_BYTES = 262144;
    private static final int MIN_TURN_LIMIT_BYTES = 4096;
    private static final int MAX_TURN_LIMIT_BYTES = 1048576;

    private int maxEvents = DEFAULT_MAX_EVENTS;
    private int maxPayloadBytes = DEFAULT_MAX_PAYLOAD_BYTES;
    private int maxTurnBytes = DEFAULT_MAX_TURN_BYTES;

    public void setMaxEvents(int value) {
        maxEvents = bounded(value, MIN_EVENT_LIMIT, MAX_EVENT_LIMIT);
    }

    public void setMaxPayloadBytes(int value) {
        maxPayloadBytes = bounded(value, MIN_PAYLOAD_LIMIT_BYTES, MAX_PAYLOAD_LIMIT_BYTES);
    }

    public void setMaxTurnBytes(int value) {
        maxTurnBytes = bounded(value, MIN_TURN_LIMIT_BYTES, MAX_TURN_LIMIT_BYTES);
    }

    private int bounded(int value, int minimum, int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException("Trace limit outside supported range");
        }
        return value;
    }
}
