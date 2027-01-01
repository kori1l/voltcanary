package com.voltcanary.common.web;

import java.util.Collection;
import java.util.UUID;

/** Removal of the device data that one service owns. Every step can be repeated. */
public interface DeviceHistoryCleanup {
    /** @param purge false stops new writes for the device; true also deletes its stored history */
    void close(UUID deviceId, boolean purge);

    /** Deletes data that is stored by source and not by device. */
    default void purgeSources(Collection<UUID> sourceIds) {}
}
