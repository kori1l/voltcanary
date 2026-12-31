package com.voltcanary.telemetry.variable;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.common.events.telemetry.ProcessingContext;
import com.voltcanary.common.web.JdbcDeviceFence;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ProcessingBundles {

    private final JdbcDeviceFence fence;
    private final ProcessingBundleStore store;
    private final ObjectMapper mapper;

    @Transactional
    public void apply(SourceProcessingConfigEvent event) {
        if (
            event == null ||
            event.dataSourceId() == null ||
            event.accountId() == null ||
            event.deviceId() == null ||
            event.generation() < 1 ||
            event.digest() == null ||
            !event.digest().matches(SourceProcessingConfigEvent.DIGEST_PATTERN) ||
            event.bindings().size() > SourceProcessingConfigEvent.MAX_BINDINGS
        ) {
            throw new IllegalArgumentException("Invalid processing bundle");
        }
        if (!fence.writable(event.deviceId())) {
            return;
        }
        var existing = store.find(event.dataSourceId(), event.generation());
        if (existing.isPresent()) {
            if (!existing.get().digest().equals(event.digest())) {
                throw new IllegalArgumentException("Conflicting processing digest");
            }
            return;
        }
        store.lockSource(event.dataSourceId());
        store.insert(event, json(event));
        if (store.latestGeneration(event.dataSourceId()) == event.generation()) {
            store.replaceCatalogue(event);
        }
    }

    public Optional<SourceProcessingConfigEvent> find(ProcessingContext context) {
        return store.find(context.dataSourceId(), context.generation()).map(bundle -> {
            if (!context.digest().equals(bundle.digest())) {
                throw new IllegalArgumentException("Processing digest mismatch");
            }
            return decode(bundle.json());
        });
    }

    public String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot encode processing data", failure);
        }
    }

    private SourceProcessingConfigEvent decode(String json) {
        try {
            return mapper.readValue(json, SourceProcessingConfigEvent.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Invalid persisted processing bundle", failure);
        }
    }
}
