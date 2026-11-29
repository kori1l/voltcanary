package com.voltcanary.device.configurable.port;

import com.voltcanary.vcl.VclCircleRevision;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CircleFeatureStore {
    UUID account(UUID actor, boolean lock);
    List<VclCircleRevision> page(UUID account, UUID after, int limit);
    Optional<Long> head(UUID account, UUID id);
    long count(UUID account);
    void advanceHead(UUID account, UUID id, long previous, long next);
    void insertRevision(VclCircleRevision result);
    VclCircleRevision revision(UUID account, UUID id, long revision);
}
