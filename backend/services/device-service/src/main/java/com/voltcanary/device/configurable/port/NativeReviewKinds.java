package com.voltcanary.device.configurable.port;

import com.voltcanary.device.configurable.domain.NativeReviewKind;
import java.util.List;
import java.util.UUID;

public interface NativeReviewKinds {
    List<NativeReviewKind> kinds(UUID account, UUID actor, UUID id);
}
