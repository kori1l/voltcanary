package com.voltcanary.ingestion.adapter.mqtt;

import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class MqttTopicResolver {

    private static final Pattern TELEMETRY_TOPIC = Pattern.compile(
        "voltcanary/sources/(?<source>[^/+#]+)/telemetry"
    );

    public Optional<String> sourceId(String topic) {
        if (topic == null || topic.isBlank()) {
            return Optional.empty();
        }
        var match = TELEMETRY_TOPIC.matcher(topic);
        if (!match.matches()) {
            return Optional.empty();
        }
        String source = match.group("source");
        // Normalization must never turn a different broker topic into this source.
        if (!source.equals(source.trim()) || !source.equals(source.strip())) {
            return Optional.empty();
        }
        return Optional.of(source);
    }
}
