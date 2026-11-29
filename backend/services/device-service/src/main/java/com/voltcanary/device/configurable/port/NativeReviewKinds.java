package com.voltcanary.device.configurable.port;

import java.util.List;
import java.util.UUID;

public interface NativeReviewKinds {
    List<String> kinds(UUID account, UUID actor, UUID id);
}
