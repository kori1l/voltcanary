package com.voltcanary.device.variable.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.common.events.device.SourceProcessingConfigEvent;
import com.voltcanary.device.event.DeviceOutboxService;
import com.voltcanary.device.event.SourceRuntimeConfigEventPublisher;
import com.voltcanary.device.repository.DataSourceRepository;
import com.voltcanary.device.variable.port.VariableBundleStore;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class JdbcVariableBundles implements VariableBundleStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final DeviceOutboxService outbox;
    private final DataSourceRepository sources;
    private final SourceRuntimeConfigEventPublisher runtime;
    private final Clock clock;

    public long desiredGeneration(UUID source) {
        Long latest = jdbc.queryForObject(
            "select max(generation) from source_processing_bundles where data_source_id=?",
            Long.class,
            source
        );
        return latest == null ? 0 : latest;
    }

    public void publish(SourceProcessingConfigEvent event) {
        String payload;
        try {
            payload = mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(event);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize processing bundle", failure);
        }
        jdbc.update(
            """
            insert into source_processing_bundles
            (data_source_id,generation,account_id,device_id,digest,bundle_json,created_at) values(?,?,?,?,?,?,?)
            """,
            event.dataSourceId(),
            event.generation(),
            event.accountId(),
            event.deviceId(),
            event.digest(),
            payload,
            Timestamp.from(event.occurredAt())
        );
        outbox.enqueue(
            "processing:" + event.dataSourceId() + ":" + event.generation(),
            "source.processing-config.v1",
            event.dataSourceId().toString(),
            event
        );
        var source = sources.findById(event.dataSourceId()).orElseThrow();
        source.setUpdatedAt(clock.instant());
        runtime.publish(event.accountId(), sources.saveAndFlush(source));
    }
}
