package com.voltcanary.device.variable.adapter;

import com.voltcanary.device.repository.DeviceTypeRepository;
import com.voltcanary.device.variable.port.VariableTypeCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RepositoryVariableTypes implements VariableTypeCatalog {

    private final DeviceTypeRepository types;

    public boolean exists(String code) {
        return types.findByCode(code).isPresent();
    }
}
