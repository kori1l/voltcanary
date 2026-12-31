package com.voltcanary.analytics.vcl;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Which compiled rules of an account still read one revision of a dataset. */
@FunctionalInterface
public interface RuleDatasetDependencies {
    JsonNode inspect(UUID account, UUID dataset, long revision);
}
