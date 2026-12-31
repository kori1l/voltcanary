package com.voltcanary.device.domain;

import com.voltcanary.common.events.device.SourceProcessingConfigEvent;

/** @param cursor position in the journal, from which a reader continues */
public record StoredProcessingBundle(long cursor, SourceProcessingConfigEvent bundle) {}
