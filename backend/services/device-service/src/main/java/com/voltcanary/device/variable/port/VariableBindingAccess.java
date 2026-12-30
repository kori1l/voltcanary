package com.voltcanary.device.variable.port;

import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.variable.domain.VariableBinding;
import java.util.List;
import java.util.UUID;

public interface VariableBindingAccess {
    record Source(
        UUID accountId,
        UUID deviceId,
        UUID sourceId,
        String externalId,
        String deviceType,
        DataSourceType sourceType,
        String mappingJson,
        boolean active
    ) {}

    Source source(UUID account, UUID device, UUID source, boolean lock);
    List<VariableBinding> bindings(UUID source);
    void save(UUID actor, VariableBinding binding, boolean insert);
}
