package com.voltcanary.device.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.configurable.domain.NativeDataset;
import com.voltcanary.device.configurable.port.NativeDatasetCatalog;
import com.voltcanary.device.configurable.port.NativeOwnerMetadata;
import com.voltcanary.vcl.VclMetadata;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class NativeOwnerMetadataFactory implements NativeOwnerMetadata {

    private final DataSource source;
    private final NativeDatasetCatalog catalog;

    public VclMetadata forActor(UUID account, UUID actor) {
        return new NativeDatasetMetadata(source, catalog, account, actor);
    }

    public boolean historyReady(NativeDataset dataset) {
        return JdbcNativeHistoryRows.ready(source, dataset);
    }

    public JsonNode queryCapabilities() {
        return JdbcNativeRowQueries.capabilities();
    }
}
