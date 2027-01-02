package com.voltcanary.aiagent.adapter;

import com.voltcanary.aiagent.port.AlertReads;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

@RequiredArgsConstructor
public final class AlertHttpReads implements AlertReads {

    private static final String ALERTS = "/alerts/";
    private static final String RULES = "/alert-rules";

    private final RestClient client;

    @Override
    public Page alerts(Filter filter, int size, String authorization) {
        var path = UriComponentsBuilder.fromPath("/alerts/page").queryParam("size", size);
        add(path, "deviceId", filter.deviceId());
        add(path, "ruleId", filter.ruleId());
        add(path, "status", filter.status());
        add(path, "severity", filter.severity());
        add(path, "from", filter.from());
        add(path, "to", filter.to());
        return read(path.toUriString(), authorization, Page.class);
    }

    @Override
    public Alert alert(UUID alertId, String authorization) {
        return read(ALERTS + alertId, authorization, Alert.class);
    }

    @Override
    public List<Delivery> deliveries(UUID alertId, String authorization) {
        return List.of(
            read(ALERTS + alertId + "/notification-attempts", authorization, Delivery[].class)
        );
    }

    @Override
    public List<Rule> rules(Boolean enabled, int size, String authorization) {
        var path = UriComponentsBuilder.fromPath(RULES).queryParam("size", size);
        add(path, "enabled", enabled);
        return List.of(read(path.toUriString(), authorization, Rule[].class));
    }

    @Override
    public List<Rule> effectiveRules(UUID deviceId, String authorization) {
        return List.of(
            read(RULES + "/effective?deviceId=" + deviceId, authorization, Rule[].class)
        );
    }

    @Override
    public Rule rule(UUID ruleId, String authorization) {
        return read(RULES + "/" + ruleId, authorization, Rule.class);
    }

    private static void add(UriComponentsBuilder path, String name, Object value) {
        if (value != null) {
            path.queryParam(name, value);
        }
    }

    private <T> T read(String path, String authorization, Class<T> type) {
        T response = PlanningContextRead.read(client, path, authorization, false, type);
        if (response == null) {
            throw new IllegalStateException("The alert owner returned an empty response");
        }
        return response;
    }
}
