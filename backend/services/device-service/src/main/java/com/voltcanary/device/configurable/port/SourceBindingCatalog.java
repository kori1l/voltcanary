package com.voltcanary.device.configurable.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.device.event.SourceBindingPublications;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.util.UUID;

public interface SourceBindingCatalog extends SourceBindingPublications {
    VclSourceBindingDescription describe(UUID actorId, UUID sourceId, Long schemaRevision);
    JsonNode normalization(VclSourceBindingDescription source);
}
