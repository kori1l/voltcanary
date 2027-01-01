package com.voltcanary.alert.configurable.port;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Finds what still uses one exact schema revision of a dataset. */
public interface DatasetDependencies {
    JsonNode inspect(UUID account, UUID dataset, long revision);
}
