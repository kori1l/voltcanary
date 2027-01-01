package com.voltcanary.device.domain;

import java.util.UUID;

/** A variable that is calculated for one source. */
public record SourceVariable(UUID dataSourceId, UUID variableId) {}
