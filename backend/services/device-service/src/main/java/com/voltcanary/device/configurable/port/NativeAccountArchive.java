package com.voltcanary.device.configurable.port;

import java.util.UUID;

public interface NativeAccountArchive {
    /** Joins account deletion's existing transaction and row fence. */
    void archive(UUID accountId);
}
