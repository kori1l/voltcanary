package com.voltcanary.device.event;

import com.voltcanary.common.events.device.SourceBindingSchemaEvent;
import com.voltcanary.device.domain.DataSource;
import java.util.Optional;
import java.util.UUID;

/** The binding schema that is published together with the runtime configuration of a source. */
public interface SourceBindingPublications {
    void record(UUID accountId, DataSource source);
    Optional<SourceBindingSchemaEvent> publication(UUID accountId, UUID sourceId);
}
